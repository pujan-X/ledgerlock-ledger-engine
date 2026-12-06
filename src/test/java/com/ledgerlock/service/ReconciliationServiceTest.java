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

        ReconciliationService service = new ReconciliationService(
                accountRepository,
                ledgerEntryRepository,
                transactionRepository,
                reconciliationReportRepository,
                auditService,
                new LedgerMetrics(new SimpleMeterRegistry()),
                transactionManager
        );

        ReconciliationReportResponse report = service.runReconciliation("admin@ledgerlock.dev");

        assertThat(report.status()).isEqualTo(ReconciliationStatus.DRIFT_DETECTED);
        assertThat(report.accountsChecked()).isEqualTo(1050);
        assertThat(report.mismatchedAccounts()).isEqualTo(1050);
        assertThat(report.totalDiscrepancyCount()).isEqualTo(1050);
        assertThat(report.discrepancies()).hasSize(ReconciliationService.MAX_STORED_DISCREPANCIES);
    }
}
