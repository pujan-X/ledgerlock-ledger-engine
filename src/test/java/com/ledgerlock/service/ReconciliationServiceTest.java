package com.ledgerlock.service;

import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.domain.entity.ReconciliationReport;
import com.ledgerlock.domain.enums.AccountType;
import com.ledgerlock.domain.enums.EntryDirection;
import com.ledgerlock.domain.enums.ReconciliationStatus;
import com.ledgerlock.dto.response.ReconciliationReportResponse;
import com.ledgerlock.metrics.LedgerMetrics;
import com.ledgerlock.repository.AccountRepository;
import com.ledgerlock.repository.LedgerEntryRepository;
import com.ledgerlock.repository.ReconciliationReportRepository;
import com.ledgerlock.repository.TransactionRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReconciliationServiceTest {

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private LedgerEntryRepository ledgerEntryRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private ReconciliationReportRepository reconciliationReportRepository;

    @Mock
    private AuditService auditService;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Test
    void capsStoredDiscrepanciesAt1000WhileKeepingExactTotalMismatchCount() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        int totalAccounts = 1050;
        List<Account> driftedAccounts = new ArrayList<>(totalAccounts);
        for (int i = 0; i < totalAccounts; i++) {
            Account account = new Account(
                    UUID.randomUUID(), UUID.randomUUID(), "Drifted-" + i, AccountType.CUSTOMER_WALLET, "USD", false
            );
            account.applyCredit(new BigDecimal("10.00"));
            driftedAccounts.add(account);
        }

        when(accountRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(driftedAccounts));
        when(ledgerEntryRepository.computeBalancesForAccountIds(any())).thenReturn(List.of());
        when(ledgerEntryRepository.findLatestBalanceAfterForAccountIds(any())).thenReturn(List.of());
        when(transactionRepository.findUnbalancedTransactionIds()).thenReturn(List.of());
        when(ledgerEntryRepository.sumAmountByDirection(EntryDirection.DEBIT)).thenReturn(BigDecimal.ZERO);
        when(ledgerEntryRepository.sumAmountByDirection(EntryDirection.CREDIT)).thenReturn(BigDecimal.ZERO);
        when(reconciliationReportRepository.save(any(ReconciliationReport.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        ReconciliationService service = createService();

        ReconciliationReportResponse report = service.runReconciliation("admin@ledgerlock.dev");

        assertThat(report.status()).isEqualTo(ReconciliationStatus.DRIFT_DETECTED);
        assertThat(report.accountsChecked()).isEqualTo(1050);
        assertThat(report.mismatchedAccounts()).isEqualTo(1050);
        assertThat(report.totalDiscrepancyCount()).isEqualTo(1050);
        assertThat(report.discrepancies()).hasSize(ReconciliationService.MAX_STORED_DISCREPANCIES);
    }

    @Test
    void detectsDriftWhenOnlyUnbalancedTransactionsExist() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(accountRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        when(transactionRepository.findUnbalancedTransactionIds()).thenReturn(List.of(UUID.randomUUID()));
        when(ledgerEntryRepository.sumAmountByDirection(EntryDirection.DEBIT)).thenReturn(BigDecimal.ZERO);
        when(ledgerEntryRepository.sumAmountByDirection(EntryDirection.CREDIT)).thenReturn(BigDecimal.ZERO);
        when(reconciliationReportRepository.save(any(ReconciliationReport.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        ReconciliationReportResponse report = createService().runReconciliation("admin@ledgerlock.dev");

        assertThat(report.status()).isEqualTo(ReconciliationStatus.DRIFT_DETECTED);
        assertThat(report.mismatchedAccounts()).isZero();
        assertThat(report.unbalancedTransactions()).isEqualTo(1);
        assertThat(report.globalBalanced()).isTrue();
    }

    @Test
    void detectsDriftWhenOnlyGlobalDebitsAndCreditsMismatch() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(accountRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        when(transactionRepository.findUnbalancedTransactionIds()).thenReturn(List.of());
        when(ledgerEntryRepository.sumAmountByDirection(EntryDirection.DEBIT)).thenReturn(new BigDecimal("100.0000"));
        when(ledgerEntryRepository.sumAmountByDirection(EntryDirection.CREDIT)).thenReturn(new BigDecimal("90.0000"));
        when(reconciliationReportRepository.save(any(ReconciliationReport.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        ReconciliationReportResponse report = createService().runReconciliation("admin@ledgerlock.dev");

        assertThat(report.status()).isEqualTo(ReconciliationStatus.DRIFT_DETECTED);
        assertThat(report.mismatchedAccounts()).isZero();
        assertThat(report.unbalancedTransactions()).isZero();
        assertThat(report.globalBalanced()).isFalse();
    }

    @Test
    void detectsDriftWhenOnlyCurrencyTotalsAreNonZero() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        Account usdAccount = new Account(
                UUID.randomUUID(), UUID.randomUUID(), "USD Wallet", AccountType.CUSTOMER_WALLET, "USD", false
        );
        usdAccount.applyCredit(new BigDecimal("100.0000"));

        Account eurAccount = new Account(
                UUID.randomUUID(), UUID.randomUUID(), "EUR Settlement", AccountType.ASSET, "EUR", true
        );
        eurAccount.applyDebit(new BigDecimal("100.0000"));

        when(accountRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(usdAccount, eurAccount)));
        when(ledgerEntryRepository.computeBalancesForAccountIds(any())).thenReturn(List.of(
                computedBalance(usdAccount.getId(), new BigDecimal("100.0000")),
                computedBalance(eurAccount.getId(), new BigDecimal("-100.0000"))
        ));
        when(ledgerEntryRepository.findLatestBalanceAfterForAccountIds(any())).thenReturn(List.of(
                latestBalanceAfter(usdAccount.getId(), new BigDecimal("100.0000")),
                latestBalanceAfter(eurAccount.getId(), new BigDecimal("-100.0000"))
        ));
        when(transactionRepository.findUnbalancedTransactionIds()).thenReturn(List.of());
        when(ledgerEntryRepository.sumAmountByDirection(EntryDirection.DEBIT)).thenReturn(new BigDecimal("100.0000"));
        when(ledgerEntryRepository.sumAmountByDirection(EntryDirection.CREDIT)).thenReturn(new BigDecimal("100.0000"));
        when(reconciliationReportRepository.save(any(ReconciliationReport.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        ReconciliationReportResponse report = createService().runReconciliation("admin@ledgerlock.dev");

        assertThat(report.status()).isEqualTo(ReconciliationStatus.DRIFT_DETECTED);
        assertThat(report.mismatchedAccounts()).isZero();
        assertThat(report.unbalancedTransactions()).isZero();
        assertThat(report.globalBalanced()).isTrue();
        assertThat(report.currencyTotals().get("USD")).isEqualByComparingTo("100.0000");
        assertThat(report.currencyTotals().get("EUR")).isEqualByComparingTo("-100.0000");
    }

    private ReconciliationService createService() {
        return new ReconciliationService(
                accountRepository,
                ledgerEntryRepository,
                transactionRepository,
                reconciliationReportRepository,
                auditService,
                new LedgerMetrics(new SimpleMeterRegistry()),
                transactionManager
        );
    }

    private static LedgerEntryRepository.AccountComputedBalance computedBalance(UUID accountId, BigDecimal balance) {
        return new LedgerEntryRepository.AccountComputedBalance() {
            @Override
            public UUID getAccountId() {
                return accountId;
            }

            @Override
            public BigDecimal getComputedBalance() {
                return balance;
            }
        };
    }

    private static LedgerEntryRepository.AccountLatestBalanceAfter latestBalanceAfter(UUID accountId, BigDecimal after) {
        return new LedgerEntryRepository.AccountLatestBalanceAfter() {
            @Override
            public UUID getAccountId() {
                return accountId;
            }

            @Override
            public BigDecimal getBalanceAfter() {
                return after;
            }
        };
    }
}
