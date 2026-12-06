package com.ledgerlock.service;

import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.domain.entity.LedgerEntry;
import com.ledgerlock.domain.entity.Transaction;
import com.ledgerlock.domain.enums.AccountStatus;
import com.ledgerlock.domain.enums.AccountType;
import com.ledgerlock.domain.enums.EntryDirection;
import com.ledgerlock.domain.enums.TransactionStatus;
import com.ledgerlock.domain.enums.TransactionType;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.dto.request.DepositRequest;
import com.ledgerlock.dto.request.ReverseTransactionRequest;
import com.ledgerlock.dto.request.TransferRequest;
import com.ledgerlock.dto.response.TransactionResponse;
import com.ledgerlock.exception.AccountNotActiveException;
import com.ledgerlock.exception.CurrencyMismatchException;
import com.ledgerlock.exception.InsufficientFundsException;
import com.ledgerlock.exception.InvalidAmountException;
import com.ledgerlock.exception.ReversalBalanceViolationException;
import com.ledgerlock.exception.TransactionAlreadyReversedException;
import com.ledgerlock.exception.TransactionReversalNotAllowedException;
import com.ledgerlock.mapper.TransactionMapper;
import com.ledgerlock.metrics.LedgerMetrics;
import com.ledgerlock.repository.AccountRepository;
import com.ledgerlock.repository.LedgerEntryRepository;
import com.ledgerlock.repository.TransactionRepository;
import com.ledgerlock.security.LedgerUserPrincipal;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LedgerServiceTest {

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private LedgerEntryRepository ledgerEntryRepository;

    @Mock
    private SettlementAccountService settlementAccountService;

    @Mock
    private AuditService auditService;

    private LedgerService ledgerService;

    @BeforeEach
    void setUp() {
        ledgerService = new LedgerService(
                accountRepository,
                transactionRepository,
                ledgerEntryRepository,
                settlementAccountService,
                auditService,
                new TransactionMapper(),
                new LedgerMetrics(new SimpleMeterRegistry())
        );
    }

    @Test
    void lockOrderIsAlwaysAscendingRegardlessOfFromAndToOrder() {
        // Test across the signed/unsigned UUID boundary (0x7fff... < 0x8000... in PostgreSQL uuid order)
        UUID lowId = UUID.fromString("7fffffff-0000-0000-0000-000000000001");
        UUID highId = UUID.fromString("80000000-0000-0000-0000-000000000001");
        UUID ownerId = UUID.randomUUID();

        Account low = new Account(lowId, ownerId, "Low", AccountType.CUSTOMER_WALLET, "USD", false);
        Account high = new Account(highId, ownerId, "High", AccountType.CUSTOMER_WALLET, "USD", false);
        low.applyCredit(new BigDecimal("500.00"));
        high.applyCredit(new BigDecimal("500.00"));

        LedgerUserPrincipal owner = new LedgerUserPrincipal(
                ownerId, "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );

        when(accountRepository.findAllByIdInOrderByIdAscForUpdate(any())).thenReturn(List.of(low, high));
        when(transactionRepository.save(any(Transaction.class))).thenAnswer(inv -> inv.getArgument(0));
        when(ledgerEntryRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        // Transfer from highId -> lowId (reverse order)
        ledgerService.transfer(
                new TransferRequest(highId, lowId, new BigDecimal("25.00"), "Reverse order", "REF-1"),
                "key-reverse",
                owner
        );

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<UUID>> idsCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(accountRepository).findAllByIdInOrderByIdAscForUpdate(idsCaptor.capture());
        assertThat(idsCaptor.getValue()).containsExactly(lowId, highId);
    }

    @Test
    void transferCreatesBalancedDebitAndCreditEntriesAndUpdatesCachedBalances() {
        UUID ownerId = UUID.randomUUID();
        UUID fromId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID toId = UUID.fromString("20000000-0000-0000-0000-000000000002");

        Account from = new Account(fromId, ownerId, "From", AccountType.CUSTOMER_WALLET, "USD", false);
        Account to = new Account(toId, UUID.randomUUID(), "To", AccountType.CUSTOMER_WALLET, "USD", false);
        from.applyCredit(new BigDecimal("200.00"));

        LedgerUserPrincipal caller = new LedgerUserPrincipal(
                ownerId, "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );

        when(accountRepository.findAllByIdInOrderByIdAscForUpdate(List.of(fromId, toId)))
                .thenReturn(List.of(from, to));
        when(transactionRepository.save(any(Transaction.class))).thenAnswer(inv -> inv.getArgument(0));
        when(ledgerEntryRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        TransactionResponse response = ledgerService.transfer(
                new TransferRequest(fromId, toId, new BigDecimal("75.25"), "Payment", "INV-42"),
                "idem-transfer-1",
                caller
        );

        assertThat(from.getCachedBalance()).isEqualByComparingTo("124.7500");
        assertThat(to.getCachedBalance()).isEqualByComparingTo("75.2500");
        assertThat(response.entries()).hasSize(2);
        assertThat(response.entries().get(0).direction()).isEqualTo(EntryDirection.DEBIT);
        assertThat(response.entries().get(0).amount()).isEqualByComparingTo("75.2500");
        assertThat(response.entries().get(0).balanceAfter()).isEqualByComparingTo("124.7500");
        assertThat(response.entries().get(1).direction()).isEqualTo(EntryDirection.CREDIT);
        assertThat(response.entries().get(1).amount()).isEqualByComparingTo("75.2500");
        assertThat(response.entries().get(1).balanceAfter()).isEqualByComparingTo("75.2500");

        verify(auditService).record(
                any(),
                eq("alice@ledgerlock.dev"),
                eq("TRANSFER_POSTED"),
                eq("TRANSACTION"),
                eq(response.id().toString()),
                any()
        );
    }

    @Test
    void depositDebitsOverdraftSettlementAccountAndCreditsCustomerWallet() {
        UUID ownerId = UUID.randomUUID();
        UUID walletId = UUID.randomUUID();
        UUID settlementId = SettlementAccountService.settlementAccountId("USD");

        Account settlement = new Account(
                settlementId, UUID.randomUUID(), "SYSTEM_SETTLEMENT_USD", AccountType.ASSET, "USD", true
        );
        Account wallet = new Account(walletId, ownerId, "Wallet", AccountType.CUSTOMER_WALLET, "USD", false);

        LedgerUserPrincipal owner = new LedgerUserPrincipal(
                ownerId, "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );

        when(accountRepository.findCurrencyById(walletId)).thenReturn(Optional.of("USD"));
        when(settlementAccountService.getOrCreateSettlementAccountId("USD")).thenReturn(settlementId);
        when(accountRepository.findAllByIdInOrderByIdAscForUpdate(any()))
                .thenReturn(List.of(settlement, wallet));
        when(transactionRepository.save(any(Transaction.class))).thenAnswer(inv -> inv.getArgument(0));
        when(ledgerEntryRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        TransactionResponse response = ledgerService.deposit(
                new DepositRequest(walletId, new BigDecimal("300.00"), "ACH deposit", "ACH-1"),
                "idem-dep-1",
                owner
        );

        assertThat(settlement.getCachedBalance()).isEqualByComparingTo("-300.0000");
        assertThat(wallet.getCachedBalance()).isEqualByComparingTo("300.0000");
        assertThat(response.entries()).extracting(e -> e.direction())
                .containsExactly(EntryDirection.DEBIT, EntryDirection.CREDIT);
    }

    @Test
    void transferRejectsInsufficientFunds() {
        UUID ownerId = UUID.randomUUID();
        UUID aId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID bId = UUID.fromString("20000000-0000-0000-0000-000000000002");
        LedgerUserPrincipal owner = new LedgerUserPrincipal(
                ownerId, "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );
        Account usdFrom = new Account(aId, ownerId, "USD A", AccountType.CUSTOMER_WALLET, "USD", false);
        usdFrom.applyCredit(new BigDecimal("10.00"));
        Account usdTo = new Account(bId, ownerId, "USD B", AccountType.CUSTOMER_WALLET, "USD", false);

        when(accountRepository.findAllByIdInOrderByIdAscForUpdate(List.of(aId, bId)))
                .thenReturn(List.of(usdFrom, usdTo));

        assertThatThrownBy(() -> ledgerService.transfer(
                new TransferRequest(aId, bId, new BigDecimal("10.01"), null, null),
                "k-1",
                owner
        )).isInstanceOf(InsufficientFundsException.class);
        assertThat(usdFrom.getCachedBalance()).isEqualByComparingTo("10.0000");
        assertThat(usdTo.getCachedBalance()).isEqualByComparingTo("0.0000");
    }

    @Test
    void transferRejectsSameAccount() {
        UUID ownerId = UUID.randomUUID();
        UUID aId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        LedgerUserPrincipal owner = new LedgerUserPrincipal(
                ownerId, "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );
        Account usdFrom = new Account(aId, ownerId, "USD A", AccountType.CUSTOMER_WALLET, "USD", false);
        usdFrom.applyCredit(new BigDecimal("10.00"));

        when(accountRepository.findAllByIdInOrderByIdAscForUpdate(List.of(aId)))
                .thenReturn(List.of(usdFrom));

        assertThatThrownBy(() -> ledgerService.transfer(
                new TransferRequest(aId, aId, new BigDecimal("1.00"), null, null),
                "k-2",
                owner
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void transferRejectsCurrencyMismatch() {
        UUID ownerId = UUID.randomUUID();
        UUID aId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID bId = UUID.fromString("20000000-0000-0000-0000-000000000002");
        LedgerUserPrincipal owner = new LedgerUserPrincipal(
                ownerId, "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );
        Account usdFrom = new Account(aId, ownerId, "USD A", AccountType.CUSTOMER_WALLET, "USD", false);
        usdFrom.applyCredit(new BigDecimal("10.00"));
        Account eurTo = new Account(bId, ownerId, "EUR B", AccountType.CUSTOMER_WALLET, "EUR", false);

        when(accountRepository.findAllByIdInOrderByIdAscForUpdate(List.of(aId, bId)))
                .thenReturn(List.of(usdFrom, eurTo));

        assertThatThrownBy(() -> ledgerService.transfer(
                new TransferRequest(aId, bId, new BigDecimal("5.00"), null, null),
                "k-3",
                owner
        )).isInstanceOf(CurrencyMismatchException.class);
    }

    @Test
    void transferRejectsInactiveAccount() {
        UUID ownerId = UUID.randomUUID();
        UUID aId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID bId = UUID.fromString("20000000-0000-0000-0000-000000000002");
        LedgerUserPrincipal owner = new LedgerUserPrincipal(
                ownerId, "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );
        Account usdFrom = new Account(aId, ownerId, "USD A", AccountType.CUSTOMER_WALLET, "USD", false);
        usdFrom.applyCredit(new BigDecimal("10.00"));
        Account usdTo = new Account(bId, ownerId, "USD B", AccountType.CUSTOMER_WALLET, "USD", false);
        usdTo.setStatus(AccountStatus.FROZEN);

        when(accountRepository.findAllByIdInOrderByIdAscForUpdate(List.of(aId, bId)))
                .thenReturn(List.of(usdFrom, usdTo));

        assertThatThrownBy(() -> ledgerService.transfer(
                new TransferRequest(aId, bId, new BigDecimal("5.00"), null, null),
                "k-4",
                owner
        )).isInstanceOf(AccountNotActiveException.class);
    }

    @Test
    void transferRejectsInvalidAmountPrecision() {
        UUID ownerId = UUID.randomUUID();
        UUID aId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID bId = UUID.fromString("20000000-0000-0000-0000-000000000002");
        LedgerUserPrincipal owner = new LedgerUserPrincipal(
                ownerId, "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );
        Account usdFrom = new Account(aId, ownerId, "USD A", AccountType.CUSTOMER_WALLET, "USD", false);
        usdFrom.applyCredit(new BigDecimal("10.00"));
        Account usdTo = new Account(bId, ownerId, "USD B", AccountType.CUSTOMER_WALLET, "USD", false);

        when(accountRepository.findAllByIdInOrderByIdAscForUpdate(List.of(aId, bId)))
                .thenReturn(List.of(usdFrom, usdTo));

        assertThatThrownBy(() -> ledgerService.transfer(
                new TransferRequest(aId, bId, new BigDecimal("1.12345"), null, null),
                "k-5",
                owner
        )).isInstanceOf(InvalidAmountException.class);
        assertThatThrownBy(() -> LedgerService.validateAndNormalizeAmount(new BigDecimal("1000000000000000.0000")))
                .isInstanceOf(InvalidAmountException.class);
    }

    @Test
    void customerCannotTransferFromAnotherUsersAccount() {
        UUID aliceId = UUID.randomUUID();
        UUID bobId = UUID.randomUUID();
        UUID bobAccountId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID aliceAccountId = UUID.fromString("20000000-0000-0000-0000-000000000002");

        Account bobAccount = new Account(bobAccountId, bobId, "Bob", AccountType.CUSTOMER_WALLET, "USD", false);
        Account aliceAccount = new Account(aliceAccountId, aliceId, "Alice", AccountType.CUSTOMER_WALLET, "USD", false);
        LedgerUserPrincipal alice = new LedgerUserPrincipal(
                aliceId, "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );

        when(accountRepository.findAllByIdInOrderByIdAscForUpdate(List.of(bobAccountId, aliceAccountId)))
                .thenReturn(List.of(bobAccount, aliceAccount));

        assertThatThrownBy(() -> ledgerService.transfer(
                new TransferRequest(bobAccountId, aliceAccountId, new BigDecimal("10.00"), null, null),
                "k-hijack",
                alice
        )).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void customerCannotTransferToSystemSettlementAccount() {
        UUID aliceId = UUID.randomUUID();
        UUID aliceAccountId = UUID.fromString("20000000-0000-0000-0000-000000000002");
        UUID settlementId = SettlementAccountService.settlementAccountId("USD");

        Account aliceAccount = new Account(aliceAccountId, aliceId, "Alice", AccountType.CUSTOMER_WALLET, "USD", false);
        Account settlement = new Account(
                settlementId, UUID.randomUUID(), "SYSTEM_SETTLEMENT_USD", AccountType.ASSET, "USD", true
        );
        LedgerUserPrincipal alice = new LedgerUserPrincipal(
                aliceId, "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );

        when(accountRepository.findAllByIdInOrderByIdAscForUpdate(any()))
                .thenReturn(List.of(aliceAccount, settlement));

        assertThatThrownBy(() -> ledgerService.transfer(
                new TransferRequest(aliceAccountId, settlementId, new BigDecimal("10.00"), null, null),
                "k-settlement",
                alice
        )).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void validateDoubleEntryBalancedRejectsImbalancedEntries() {
        UUID txId = UUID.randomUUID();
        LedgerEntry debit = LedgerEntry.of(txId, UUID.randomUUID(), EntryDirection.DEBIT,
                new BigDecimal("10.00"), BigDecimal.ZERO);
        LedgerEntry credit = LedgerEntry.of(txId, UUID.randomUUID(), EntryDirection.CREDIT,
                new BigDecimal("9.99"), new BigDecimal("9.99"));

        assertThatThrownBy(() -> LedgerService.validateDoubleEntryBalanced(List.of(debit, credit)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Double-entry invariant violated");
    }

    @Test
    void reverseTransactionCreatesCompensatingEntriesAndMarksOriginalReversed() {
        UUID adminId = UUID.randomUUID();
        UUID originalTxId = UUID.randomUUID();
        UUID fromId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID toId = UUID.fromString("20000000-0000-0000-0000-000000000002");

        Account from = new Account(fromId, UUID.randomUUID(), "From", AccountType.CUSTOMER_WALLET, "USD", false);
        Account to = new Account(toId, UUID.randomUUID(), "To", AccountType.CUSTOMER_WALLET, "USD", false);
        from.applyCredit(new BigDecimal("100.00"));
        to.applyCredit(new BigDecimal("50.00"));

        Transaction original = new Transaction(
                originalTxId, adminId, "orig-key", "orig-hash",
                TransactionType.TRANSFER, TransactionStatus.POSTED,
                "Transfer", "REF-1", null, "req-1"
        );
        LedgerEntry eDebit = LedgerEntry.of(originalTxId, fromId, EntryDirection.DEBIT,
                new BigDecimal("50.00"), new BigDecimal("100.00"));
        LedgerEntry eCredit = LedgerEntry.of(originalTxId, toId, EntryDirection.CREDIT,
                new BigDecimal("50.00"), new BigDecimal("50.00"));

        LedgerUserPrincipal admin = new LedgerUserPrincipal(
                adminId, "admin@ledgerlock.dev", "", true, Set.of(UserRole.ADMIN)
        );

        when(transactionRepository.findByIdForUpdate(originalTxId)).thenReturn(Optional.of(original));
        when(transactionRepository.existsByReversalOf(originalTxId)).thenReturn(false);
        when(ledgerEntryRepository.findByTransactionIdOrderByIdAsc(originalTxId)).thenReturn(List.of(eDebit, eCredit));
        when(accountRepository.findAllByIdInOrderByIdAscForUpdate(List.of(fromId, toId)))
                .thenReturn(List.of(from, to));
        when(transactionRepository.save(any(Transaction.class))).thenAnswer(inv -> inv.getArgument(0));
        when(ledgerEntryRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        TransactionResponse rev = ledgerService.reverseTransaction(
                originalTxId, new ReverseTransactionRequest("Mistake"), "rev-key-1", admin
        );

        assertThat(rev.type()).isEqualTo(TransactionType.REVERSAL);
        assertThat(rev.reversalOf()).isEqualTo(originalTxId);
        assertThat(original.getStatus()).isEqualTo(TransactionStatus.REVERSED);
        assertThat(from.getCachedBalance()).isEqualByComparingTo("150.0000");
        assertThat(to.getCachedBalance()).isEqualByComparingTo("0.0000");
        assertThat(rev.entries()).hasSize(2);
        assertThat(rev.entries().get(0).direction()).isEqualTo(EntryDirection.CREDIT);
        assertThat(rev.entries().get(1).direction()).isEqualTo(EntryDirection.DEBIT);
    }

    @Test
    void reverseTransactionRejectsAlreadyReversedReversalTypeAndBalanceViolation() {
        UUID adminId = UUID.randomUUID();
        LedgerUserPrincipal admin = new LedgerUserPrincipal(
                adminId, "admin@ledgerlock.dev", "", true, Set.of(UserRole.ADMIN)
        );

        // Already reversed
        UUID reversedId = UUID.randomUUID();
        Transaction reversedTx = new Transaction(
                reversedId, adminId, "k1", "h1",
                TransactionType.TRANSFER, TransactionStatus.REVERSED,
                null, null, null, "r1"
        );
        when(transactionRepository.findByIdForUpdate(reversedId)).thenReturn(Optional.of(reversedTx));
        assertThatThrownBy(() -> ledgerService.reverseTransaction(reversedId, null, "rk1", admin))
                .isInstanceOf(TransactionAlreadyReversedException.class);

        // Cannot reverse a REVERSAL
        UUID reversalId = UUID.randomUUID();
        Transaction reversalTx = new Transaction(
                reversalId, adminId, "k2", "h2",
                TransactionType.REVERSAL, TransactionStatus.POSTED,
                null, null, reversedId, "r2"
        );
        when(transactionRepository.findByIdForUpdate(reversalId)).thenReturn(Optional.of(reversalTx));
        assertThatThrownBy(() -> ledgerService.reverseTransaction(reversalId, null, "rk2", admin))
                .isInstanceOf(TransactionReversalNotAllowedException.class);

        // Balance rule violation on reversal
        UUID txId = UUID.randomUUID();
        UUID fromId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID toId = UUID.fromString("20000000-0000-0000-0000-000000000002");
        Account from = new Account(fromId, UUID.randomUUID(), "From", AccountType.CUSTOMER_WALLET, "USD", false);
        Account to = new Account(toId, UUID.randomUUID(), "To", AccountType.CUSTOMER_WALLET, "USD", false);
        to.applyCredit(new BigDecimal("10.00")); // Needs $50 to reverse, only $10 available!

        Transaction postedTx = new Transaction(
                txId, adminId, "k3", "h3",
                TransactionType.TRANSFER, TransactionStatus.POSTED,
                null, null, null, "r3"
        );
        when(transactionRepository.findByIdForUpdate(txId)).thenReturn(Optional.of(postedTx));
        when(transactionRepository.existsByReversalOf(txId)).thenReturn(false);
        when(ledgerEntryRepository.findByTransactionIdOrderByIdAsc(txId)).thenReturn(List.of(
                LedgerEntry.of(txId, fromId, EntryDirection.DEBIT, new BigDecimal("50.00"), BigDecimal.ZERO),
                LedgerEntry.of(txId, toId, EntryDirection.CREDIT, new BigDecimal("50.00"), new BigDecimal("50.00"))
        ));
        when(accountRepository.findAllByIdInOrderByIdAscForUpdate(List.of(fromId, toId)))
                .thenReturn(List.of(from, to));

        assertThatThrownBy(() -> ledgerService.reverseTransaction(txId, null, "rk3", admin))
                .isInstanceOf(ReversalBalanceViolationException.class);
    }

    @Test
    void reverseTransactionRejectsNonPostedStatus() {
        UUID adminId = UUID.randomUUID();
        LedgerUserPrincipal admin = new LedgerUserPrincipal(
                adminId, "admin@ledgerlock.dev", "", true, Set.of(UserRole.ADMIN)
        );
        UUID failedId = UUID.randomUUID();
        Transaction failedTx = new Transaction(
                failedId, adminId, "k-failed", "h-failed",
                TransactionType.TRANSFER, TransactionStatus.FAILED,
                null, null, null, "r-failed"
        );
        when(transactionRepository.findByIdForUpdate(failedId)).thenReturn(Optional.of(failedTx));
        when(transactionRepository.existsByReversalOf(failedId)).thenReturn(false);

        assertThatThrownBy(() -> ledgerService.reverseTransaction(failedId, null, "rk-failed", admin))
                .isInstanceOf(TransactionReversalNotAllowedException.class);
    }
}

