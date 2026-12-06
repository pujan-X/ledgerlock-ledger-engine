package com.ledgerlock.service;

import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.domain.entity.AccountDiscrepancy;
import com.ledgerlock.domain.entity.ReconciliationReport;
import com.ledgerlock.domain.enums.EntryDirection;
import com.ledgerlock.domain.enums.ReconciliationStatus;
import com.ledgerlock.dto.response.PageResponse;
import com.ledgerlock.dto.response.ReconciliationReportResponse;
import com.ledgerlock.exception.ResourceNotFoundException;
import com.ledgerlock.metrics.LedgerMetrics;
import com.ledgerlock.repository.AccountRepository;
import com.ledgerlock.repository.LedgerEntryRepository;
import com.ledgerlock.repository.ReconciliationReportRepository;
import com.ledgerlock.repository.TransactionRepository;
import com.ledgerlock.util.LogMasker;
import com.ledgerlock.util.PaginationUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Verifies ledger integrity without mutating balances or blocking concurrent money movements.
 *
 * <p><b>Why READ ONLY + REPEATABLE READ:</b>
 * PostgreSQL's {@code REPEATABLE READ} isolation level takes a single MVCC snapshot at the first
 * query and serves every subsequent query in that transaction from the exact same point-in-time
 * snapshot, without acquiring {@code FOR UPDATE} row locks. This guarantees that {@code accounts.cached_balance},
 * {@code ledger_entries}, and {@code transactions} are mutually consistent even while dozens of
 * concurrent threads actively post transfers, without introducing lock contention or deadlocks.
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);
    private static final int ACCOUNT_PAGE_SIZE = 500;
    public static final int MAX_STORED_DISCREPANCIES = 1000;
    private static final java.util.Set<String> ALLOWED_REPORT_SORT_FIELDS =
            java.util.Set.of("createdAt", "status", "accountsChecked", "mismatchedAccounts");

    private final AccountRepository accountRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final TransactionRepository transactionRepository;
    private final ReconciliationReportRepository reconciliationReportRepository;
    private final AuditService auditService;
    private final LedgerMetrics ledgerMetrics;
    private final TransactionTemplate snapshotReadTxTemplate;
    private final TransactionTemplate writeTxTemplate;

    public ReconciliationService(
            AccountRepository accountRepository,
            LedgerEntryRepository ledgerEntryRepository,
            TransactionRepository transactionRepository,
            ReconciliationReportRepository reconciliationReportRepository,
            AuditService auditService,
            LedgerMetrics ledgerMetrics,
            PlatformTransactionManager transactionManager
    ) {
        this.accountRepository = accountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.transactionRepository = transactionRepository;
        this.reconciliationReportRepository = reconciliationReportRepository;
        this.auditService = auditService;
        this.ledgerMetrics = ledgerMetrics;

        this.snapshotReadTxTemplate = new TransactionTemplate(transactionManager);
        this.snapshotReadTxTemplate.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.snapshotReadTxTemplate.setReadOnly(true);
        this.snapshotReadTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        this.writeTxTemplate = new TransactionTemplate(transactionManager);
        this.writeTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public ReconciliationReportResponse runReconciliation(String triggeredBy) {
        SnapshotResult snapshot = snapshotReadTxTemplate.execute(status -> inspectSnapshot());
        if (snapshot == null) {
            throw new IllegalStateException("Reconciliation snapshot returned null");
        }

        String requestId = AuditService.currentRequestId();
        boolean allCurrenciesZero = snapshot.currencyTotals().values().stream()
                .allMatch(total -> total.compareTo(BigDecimal.ZERO) == 0);
        boolean healthy = snapshot.mismatchedAccountsCount() == 0
                && snapshot.unbalancedTransactionIds().isEmpty()
                && snapshot.globalBalanced()
                && allCurrenciesZero;
        ReconciliationStatus reportStatus = healthy ? ReconciliationStatus.OK : ReconciliationStatus.DRIFT_DETECTED;

        if (reportStatus == ReconciliationStatus.DRIFT_DETECTED) {
            for (AccountDiscrepancy discrepancy : snapshot.discrepancies()) {
                log.error(
                        "RECONCILIATION DRIFT_DETECTED accountId={} currency={} cached={} computed={} latestEntryAfter={} difference={} reason={}",
                        LogMasker.maskId(discrepancy.accountId()),
                        discrepancy.currency(),
                        discrepancy.cachedBalance(),
                        discrepancy.computedBalance(),
                        discrepancy.latestEntryBalanceAfter(),
                        discrepancy.difference(),
                        discrepancy.reason()
                );
            }
            if (snapshot.mismatchedAccountsCount() > snapshot.discrepancies().size()) {
                log.error(
                        "RECONCILIATION DRIFT_DETECTED totalMismatchedAccounts={} storedDiscrepanciesCappedAt={}",
                        snapshot.mismatchedAccountsCount(),
                        MAX_STORED_DISCREPANCIES
                );
            }
            if (!snapshot.unbalancedTransactionIds().isEmpty()) {
                log.error("RECONCILIATION DRIFT_DETECTED unbalancedTransactions={}", snapshot.unbalancedTransactionIds());
            }
            if (!snapshot.globalBalanced()) {
                log.error("RECONCILIATION DRIFT_DETECTED global imbalance totalDebits={} totalCredits={}",
                        snapshot.totalDebits(), snapshot.totalCredits());
            }
            if (!allCurrenciesZero) {
                log.error("RECONCILIATION DRIFT_DETECTED non-zero currency totals={}", snapshot.currencyTotals());
            }
        } else {
            log.info("Reconciliation completed status=OK accountsChecked={} totalDebits={} totalCredits={}",
                    snapshot.accountsChecked(), snapshot.totalDebits(), snapshot.totalCredits());
        }

        ReconciliationReport saved = writeTxTemplate.execute(status -> {
            ReconciliationReport report = new ReconciliationReport(
                    UUID.randomUUID(),
                    reportStatus,
                    snapshot.accountsChecked(),
                    snapshot.mismatchedAccountsCount(),
                    snapshot.mismatchedAccountsCount(),
                    snapshot.unbalancedTransactionIds().size(),
                    snapshot.totalDebits(),
                    snapshot.totalCredits(),
                    snapshot.globalBalanced(),
                    snapshot.currencyTotals(),
                    snapshot.discrepancies(),
                    triggeredBy,
                    requestId
            );
            ReconciliationReport persisted = reconciliationReportRepository.save(report);

            Map<String, Object> auditPayload = new LinkedHashMap<>();
            auditPayload.put("reportId", persisted.getId().toString());
            auditPayload.put("status", persisted.getStatus().name());
            auditPayload.put("accountsChecked", persisted.getAccountsChecked());
            auditPayload.put("mismatchedAccounts", persisted.getMismatchedAccounts());
            auditPayload.put("discrepanciesTruncated", snapshot.mismatchedAccountsCount() > MAX_STORED_DISCREPANCIES);
            auditPayload.put("unbalancedTransactions", persisted.getUnbalancedTransactions());
            auditPayload.put("globalBalanced", persisted.isGlobalBalanced());
            auditPayload.put("totalDebits", persisted.getTotalDebits().toPlainString());
            auditPayload.put("totalCredits", persisted.getTotalCredits().toPlainString());

            auditService.record(
                    requestId,
                    triggeredBy,
                    "RECONCILIATION_RUN",
                    "RECONCILIATION",
                    persisted.getId().toString(),
                    auditPayload
            );
            return persisted;
        });

        ledgerMetrics.recordReconciliationRun(snapshot.mismatchedAccountsCount(), Instant.now());
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public ReconciliationReportResponse getLatestReport() {
        ReconciliationReport report = reconciliationReportRepository.findTopByOrderByCreatedAtDesc()
                .orElseThrow(() -> new ResourceNotFoundException("No reconciliation reports found"));
        return toResponse(report);
    }

    @Transactional(readOnly = true)
    public PageResponse<ReconciliationReportResponse> listReports(Pageable pageable) {
        Pageable sanitized = PaginationUtils.sanitize(
                pageable,
                ALLOWED_REPORT_SORT_FIELDS,
                Sort.by(Sort.Order.desc("createdAt"))
        );
        Pageable pageOnly = PageRequest.of(sanitized.getPageNumber(), sanitized.getPageSize());
        Page<ReconciliationReportResponse> page = reconciliationReportRepository.findAllByOrderByCreatedAtDesc(pageOnly)
                .map(this::toResponse);
        return PageResponse.from(page);
    }

    private SnapshotResult inspectSnapshot() {
        int accountsChecked = 0;
        int mismatchedAccountsCount = 0;
        List<AccountDiscrepancy> discrepancies = new ArrayList<>();
        Map<String, BigDecimal> currencyTotals = new LinkedHashMap<>();

        int pageNumber = 0;
        Page<Account> page;
        do {
            page = accountRepository.findAll(PageRequest.of(pageNumber, ACCOUNT_PAGE_SIZE, Sort.by("id").ascending()));
            List<Account> accounts = page.getContent();
            if (!accounts.isEmpty()) {
                List<UUID> accountIds = accounts.stream().map(Account::getId).toList();

                Map<UUID, BigDecimal> computedMap = new LinkedHashMap<>();
                for (LedgerEntryRepository.AccountComputedBalance row
                        : ledgerEntryRepository.computeBalancesForAccountIds(accountIds)) {
                    computedMap.put(row.getAccountId(), normalizeMoney(row.getComputedBalance()));
                }

                Map<UUID, BigDecimal> latestAfterMap = new LinkedHashMap<>();
                for (LedgerEntryRepository.AccountLatestBalanceAfter row
                        : ledgerEntryRepository.findLatestBalanceAfterForAccountIds(accountIds)) {
                    latestAfterMap.put(row.getAccountId(), normalizeMoney(row.getBalanceAfter()));
                }

                for (Account account : accounts) {
                    accountsChecked++;
                    BigDecimal cached = normalizeMoney(account.getCachedBalance());
                    BigDecimal computed = computedMap.getOrDefault(account.getId(), zeroMoney());
                    BigDecimal latestAfter = latestAfterMap.getOrDefault(account.getId(), zeroMoney());

                    currencyTotals.merge(account.getCurrency(), cached, BigDecimal::add);

                    boolean computedMismatch = cached.compareTo(computed) != 0;
                    boolean latestMismatch = cached.compareTo(latestAfter) != 0;
                    if (computedMismatch || latestMismatch) {
                        mismatchedAccountsCount++;
                        if (discrepancies.size() < MAX_STORED_DISCREPANCIES) {
                            String reason = buildReason(computedMismatch, latestMismatch);
                            discrepancies.add(new AccountDiscrepancy(
                                    account.getId(),
                                    account.getName(),
                                    account.getCurrency(),
                                    cached,
                                    computed,
                                    latestAfter,
                                    cached.subtract(computed).setScale(Account.MONEY_SCALE, RoundingMode.UNNECESSARY),
                                    reason
                            ));
                        }
                    }
                }
            }
            pageNumber++;
        } while (page.hasNext());

        List<UUID> unbalancedTxIds = transactionRepository.findUnbalancedTransactionIds();
        BigDecimal totalDebits = normalizeMoney(ledgerEntryRepository.sumAmountByDirection(EntryDirection.DEBIT));
        BigDecimal totalCredits = normalizeMoney(ledgerEntryRepository.sumAmountByDirection(EntryDirection.CREDIT));
        boolean globalBalanced = totalDebits.compareTo(totalCredits) == 0;

        return new SnapshotResult(
                accountsChecked,
                mismatchedAccountsCount,
                discrepancies,
                unbalancedTxIds,
                totalDebits,
                totalCredits,
                globalBalanced,
                currencyTotals
        );
    }

    private String buildReason(boolean computedMismatch, boolean latestMismatch) {
        if (computedMismatch && latestMismatch) {
            return "cached_balance differs from computed ledger sum and latest balance_after";
        }
        if (computedMismatch) {
            return "cached_balance differs from computed ledger sum";
        }
        return "cached_balance differs from latest entry balance_after";
    }

    private BigDecimal normalizeMoney(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(Account.MONEY_SCALE, RoundingMode.UNNECESSARY);
    }

    private BigDecimal zeroMoney() {
        return BigDecimal.ZERO.setScale(Account.MONEY_SCALE, RoundingMode.UNNECESSARY);
    }

    private ReconciliationReportResponse toResponse(ReconciliationReport report) {
        return new ReconciliationReportResponse(
                report.getId(),
                report.getStatus(),
                report.getAccountsChecked(),
                report.getMismatchedAccounts(),
                report.getTotalDiscrepancyCount(),
                report.getUnbalancedTransactions(),
                report.getTotalDebits(),
                report.getTotalCredits(),
                report.isGlobalBalanced(),
                report.getCurrencyTotals(),
                report.getDiscrepancies(),
                report.getTriggeredBy(),
                report.getRequestId(),
                report.getCreatedAt()
        );
    }

    private record SnapshotResult(
            int accountsChecked,
            int mismatchedAccountsCount,
            List<AccountDiscrepancy> discrepancies,
            List<UUID> unbalancedTransactionIds,
            BigDecimal totalDebits,
            BigDecimal totalCredits,
            boolean globalBalanced,
            Map<String, BigDecimal> currencyTotals
    ) {
    }
}
