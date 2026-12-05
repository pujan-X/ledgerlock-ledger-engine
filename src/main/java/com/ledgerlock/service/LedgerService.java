package com.ledgerlock.service;

import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.domain.entity.LedgerEntry;
import com.ledgerlock.domain.entity.Transaction;
import com.ledgerlock.domain.enums.AccountStatus;
import com.ledgerlock.domain.enums.EntryDirection;
import com.ledgerlock.domain.enums.TransactionStatus;
import com.ledgerlock.domain.enums.TransactionType;
import com.ledgerlock.dto.request.DepositRequest;
import com.ledgerlock.dto.request.ReverseTransactionRequest;
import com.ledgerlock.dto.request.TransferRequest;
import com.ledgerlock.dto.request.WithdrawalRequest;
import com.ledgerlock.dto.response.TransactionResponse;
import com.ledgerlock.exception.AccountNotActiveException;
import com.ledgerlock.exception.AccountNotFoundException;
import com.ledgerlock.exception.CurrencyMismatchException;
import com.ledgerlock.exception.InsufficientFundsException;
import com.ledgerlock.exception.InvalidAmountException;
import com.ledgerlock.exception.ResourceNotFoundException;
import com.ledgerlock.exception.ReversalBalanceViolationException;
import com.ledgerlock.exception.TransactionAlreadyReversedException;
import com.ledgerlock.exception.TransactionReversalNotAllowedException;
import com.ledgerlock.mapper.TransactionMapper;
import com.ledgerlock.metrics.LedgerMetrics;
import com.ledgerlock.repository.AccountRepository;
import com.ledgerlock.repository.LedgerEntryRepository;
import com.ledgerlock.repository.TransactionRepository;
import com.ledgerlock.security.LedgerUserPrincipal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Core double-entry ledger engine handling atomic deposits, withdrawals, transfers, and reversals.
 *
 * <p><b>Sign convention (credit-positive retail banking model):</b>
 * Every account's balance equals {@code SUM(CREDIT) - SUM(DEBIT)}. A {@code CREDIT} increases an
 * account's balance and a {@code DEBIT} decreases it:
 * <ul>
 *   <li>Deposit: {@code DEBIT} system settlement account, {@code CREDIT} target account</li>
 *   <li>Withdrawal: {@code DEBIT} source account, {@code CREDIT} system settlement account</li>
 *   <li>Transfer: {@code DEBIT} source account, {@code CREDIT} destination account</li>
 *   <li>Reversal: new compensating {@code REVERSAL} transaction with swapped entry directions</li>
 * </ul>
 *
 * <p><b>Deadlock avoidance via canonical lock ordering:</b>
 * Every multi-account money movement collects all involved account IDs into a de-duplicated list
 * sorted strictly in ascending order before calling
 * {@link AccountRepository#findAllByIdInOrderByIdAscForUpdate(java.util.Collection)}. Because every
 * concurrent transaction acquires {@code SELECT ... FOR UPDATE} row locks in the same global total
 * order, a circular wait (A waiting for B while B waits for A) is impossible by construction.
 * All business validations (status, currency match, sufficient funds) execute only <em>after</em>
 * the row locks are held so decisions are never based on stale balances.
 */
@Service
public class LedgerService {

    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;

    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final SettlementAccountService settlementAccountService;
    private final AuditService auditService;
    private final TransactionMapper transactionMapper;
    private final LedgerMetrics ledgerMetrics;

    public LedgerService(
            AccountRepository accountRepository,
            TransactionRepository transactionRepository,
            LedgerEntryRepository ledgerEntryRepository,
            SettlementAccountService settlementAccountService,
            AuditService auditService,
            TransactionMapper transactionMapper,
            LedgerMetrics ledgerMetrics
    ) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.settlementAccountService = settlementAccountService;
        this.auditService = auditService;
        this.transactionMapper = transactionMapper;
        this.ledgerMetrics = ledgerMetrics;
    }

    @Transactional
    public TransactionResponse transfer(
            TransferRequest request,
            String idempotencyKey,
            LedgerUserPrincipal principal
    ) {
        return transfer(request, idempotencyKey, RequestFingerprint.forTransfer(request), principal);
    }

    /**
     * Atomically transfers funds from {@code fromAccountId} to {@code toAccountId}.
     */
    @Transactional
    public TransactionResponse transfer(
            TransferRequest request,
            String idempotencyKey,
            String requestHash,
            LedgerUserPrincipal principal
    ) {
        String normalizedKey = validateIdempotencyKey(idempotencyKey);
        List<UUID> sortedIds = sortAccountIdsAscending(request.fromAccountId(), request.toAccountId());
        Map<UUID, Account> locked = lockAccountsInOrder(sortedIds);

        Account fromAccount = requireAccount(locked, request.fromAccountId());
        Account toAccount = requireAccount(locked, request.toAccountId());

        if (fromAccount.getId().equals(toAccount.getId())) {
            throw new IllegalArgumentException("Source and destination accounts must be different");
        }
        assertActive(fromAccount);
        assertActive(toAccount);
        enforceTransferAuthorization(fromAccount, toAccount, principal);

        BigDecimal amount = validateAndNormalizeAmount(request.amount());
        assertSameCurrency(fromAccount, toAccount);
        assertSufficientFunds(fromAccount, amount);

        return postBalancedDoubleEntry(
                TransactionType.TRANSFER,
                normalizedKey,
                requestHash,
                fromAccount,
                toAccount,
                amount,
                request.description(),
                request.reference(),
                principal,
                "TRANSFER_POSTED"
        );
    }

    @Transactional
    public TransactionResponse deposit(
            DepositRequest request,
            String idempotencyKey,
            LedgerUserPrincipal principal
    ) {
        return deposit(request, idempotencyKey, RequestFingerprint.forDeposit(request), principal);
    }

    /**
     * Atomically deposits funds into {@code request.accountId()} by debiting the per-currency
     * system settlement account and crediting the target account.
     */
    @Transactional
    public TransactionResponse deposit(
            DepositRequest request,
            String idempotencyKey,
            String requestHash,
            LedgerUserPrincipal principal
    ) {
        String normalizedKey = validateIdempotencyKey(idempotencyKey);
        String currency = accountRepository.findCurrencyById(request.accountId())
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + request.accountId()));

        UUID settlementId = settlementAccountService.getOrCreateSettlementAccountId(currency);
        List<UUID> sortedIds = sortAccountIdsAscending(settlementId, request.accountId());
        Map<UUID, Account> locked = lockAccountsInOrder(sortedIds);

        Account settlementAccount = requireAccount(locked, settlementId);
        Account targetAccount = requireAccount(locked, request.accountId());

        if (SettlementAccountService.isSystemSettlementAccount(targetAccount)) {
            throw new AccessDeniedException("Direct deposits to system settlement accounts are forbidden");
        }
        assertActive(settlementAccount);
        assertActive(targetAccount);
        enforceAccountOwnershipForCustomer(targetAccount, principal, "deposit into");

        BigDecimal amount = validateAndNormalizeAmount(request.amount());
        assertSameCurrency(settlementAccount, targetAccount);

        return postBalancedDoubleEntry(
                TransactionType.DEPOSIT,
                normalizedKey,
                requestHash,
                settlementAccount,
                targetAccount,
                amount,
                request.description(),
                request.reference(),
                principal,
                "DEPOSIT_POSTED"
        );
    }

    @Transactional
    public TransactionResponse withdrawal(
            WithdrawalRequest request,
            String idempotencyKey,
            LedgerUserPrincipal principal
    ) {
        return withdrawal(request, idempotencyKey, RequestFingerprint.forWithdrawal(request), principal);
    }

    /**
     * Atomically withdraws funds from {@code request.accountId()} by debiting the source account
     * and crediting the per-currency system settlement account.
     */
    @Transactional
    public TransactionResponse withdrawal(
            WithdrawalRequest request,
            String idempotencyKey,
            String requestHash,
            LedgerUserPrincipal principal
    ) {
        String normalizedKey = validateIdempotencyKey(idempotencyKey);
        String currency = accountRepository.findCurrencyById(request.accountId())
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + request.accountId()));

        UUID settlementId = settlementAccountService.getOrCreateSettlementAccountId(currency);
        List<UUID> sortedIds = sortAccountIdsAscending(request.accountId(), settlementId);
        Map<UUID, Account> locked = lockAccountsInOrder(sortedIds);

        Account sourceAccount = requireAccount(locked, request.accountId());
        Account settlementAccount = requireAccount(locked, settlementId);

        if (SettlementAccountService.isSystemSettlementAccount(sourceAccount)) {
            throw new AccessDeniedException("Direct withdrawals from system settlement accounts are forbidden");
        }
        assertActive(sourceAccount);
        assertActive(settlementAccount);
        enforceAccountOwnershipForCustomer(sourceAccount, principal, "withdraw from");

        BigDecimal amount = validateAndNormalizeAmount(request.amount());
        assertSameCurrency(sourceAccount, settlementAccount);
        assertSufficientFunds(sourceAccount, amount);

        return postBalancedDoubleEntry(
                TransactionType.WITHDRAWAL,
                normalizedKey,
                requestHash,
                sourceAccount,
                settlementAccount,
                amount,
                request.description(),
                request.reference(),
                principal,
                "WITHDRAWAL_POSTED"
        );
    }

    @Transactional
    public TransactionResponse reverseTransaction(
            UUID originalTransactionId,
            ReverseTransactionRequest request,
            String idempotencyKey,
            LedgerUserPrincipal principal
    ) {
        return reverseTransaction(
                originalTransactionId,
                request,
                idempotencyKey,
                RequestFingerprint.forReversal(originalTransactionId, request),
                principal
        );
    }

    /**
     * Atomically creates a compensating {@code REVERSAL} transaction for an existing {@code POSTED}
     * transaction without ever mutating historical {@code ledger_entries}.
     *
     * <p>Acquires a pessimistic write lock on the original {@code transactions} row first to
     * serialize concurrent reversals, then locks all affected {@code accounts} in canonical
     * ascending ID order before checking non-negative balance invariants and posting swapped entries.
     */
    @Transactional
    public TransactionResponse reverseTransaction(
            UUID originalTransactionId,
            ReverseTransactionRequest request,
            String idempotencyKey,
            String requestHash,
            LedgerUserPrincipal principal
    ) {
        if (!principal.isAdmin()) {
            throw new AccessDeniedException("Only administrators may reverse transactions");
        }
        String normalizedKey = validateIdempotencyKey(idempotencyKey);

        Transaction original = transactionRepository.findByIdForUpdate(originalTransactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found: " + originalTransactionId));

        if (original.getType() == TransactionType.REVERSAL) {
            throw new TransactionReversalNotAllowedException(
                    "Cannot reverse transaction " + original.getId() + " because it is already a REVERSAL"
            );
        }
        if (original.getStatus() == TransactionStatus.REVERSED
                || transactionRepository.existsByReversalOf(original.getId())) {
            throw new TransactionAlreadyReversedException(
                    "Transaction " + original.getId() + " has already been reversed"
            );
        }
        if (original.getStatus() != TransactionStatus.POSTED) {
            throw new TransactionReversalNotAllowedException(
                    "Cannot reverse transaction " + original.getId() + " in status " + original.getStatus()
            );
        }

        List<LedgerEntry> originalEntries = ledgerEntryRepository.findByTransactionIdOrderByIdAsc(original.getId());
        if (originalEntries.size() < 2) {
            throw new TransactionReversalNotAllowedException(
                    "Transaction " + original.getId() + " has incomplete ledger entries and cannot be reversed"
            );
        }

        List<UUID> sortedAccountIds = sortAccountIdsAscending(
                originalEntries.stream().map(LedgerEntry::getAccountId).toArray(UUID[]::new)
        );
        Map<UUID, Account> lockedAccounts = lockAccountsInOrder(sortedAccountIds);

        String requestId = AuditService.currentRequestId();
        UUID reversalTxId = UUID.randomUUID();
        List<LedgerEntry> reversalEntries = new ArrayList<>(originalEntries.size());

        for (LedgerEntry entry : originalEntries) {
            Account account = requireAccount(lockedAccounts, entry.getAccountId());
            EntryDirection swapped = entry.getDirection().opposite();
            BigDecimal amount = entry.getAmount();
            BigDecimal balanceAfter;
            if (swapped == EntryDirection.DEBIT) {
                if (!account.isAllowOverdraft() && account.getCachedBalance().compareTo(amount) < 0) {
                    throw new ReversalBalanceViolationException(
                            "Cannot reverse transaction " + original.getId() + ": account " + account.getId()
                                    + " has insufficient balance (available=" + account.getCachedBalance()
                                    + ", required=" + amount + ") and does not allow overdraft"
                    );
                }
                balanceAfter = account.applyDebit(amount);
            } else {
                balanceAfter = account.applyCredit(amount);
            }
            reversalEntries.add(LedgerEntry.of(reversalTxId, account.getId(), swapped, amount, balanceAfter));
        }

        validateDoubleEntryBalanced(reversalEntries);

        String reason = (request != null && request.reason() != null && !request.reason().isBlank())
                ? request.reason().trim()
                : null;
        String description = reason == null
                ? "Reversal of transaction " + original.getId()
                : "Reversal of transaction " + original.getId() + ": " + reason;

        Transaction reversalTx = new Transaction(
                reversalTxId,
                principal.getUserId(),
                normalizedKey,
                requestHash,
                TransactionType.REVERSAL,
                TransactionStatus.POSTED,
                description,
                original.getReference(),
                original.getId(),
                requestId
        );

        original.markReversed();
        transactionRepository.save(original);
        Transaction savedReversal = transactionRepository.save(reversalTx);
        List<LedgerEntry> savedEntries = ledgerEntryRepository.saveAll(reversalEntries);
        accountRepository.saveAll(lockedAccounts.values());

        Map<String, Object> auditPayload = new LinkedHashMap<>();
        auditPayload.put("reversalTransactionId", reversalTxId.toString());
        auditPayload.put("originalTransactionId", original.getId().toString());
        auditPayload.put("reason", reason == null ? "" : reason);
        auditPayload.put("idempotencyKey", normalizedKey);

        auditService.record(
                requestId,
                principal.getEmail(),
                "TRANSACTION_REVERSED",
                "TRANSACTION",
                reversalTxId.toString(),
                auditPayload
        );

        return transactionMapper.toResponse(savedReversal, savedEntries);
    }

    @Transactional(readOnly = true)
    public TransactionResponse getTransaction(UUID transactionId, LedgerUserPrincipal principal) {
        Transaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found: " + transactionId));

        if (!principal.isAdmin()
                && !ledgerEntryRepository.isTransactionVisibleToOwner(transactionId, principal.getUserId())) {
            throw new AccessDeniedException("You do not have permission to view transaction " + transactionId);
        }

        List<LedgerEntry> entries = ledgerEntryRepository.findByTransactionIdOrderByIdAsc(transactionId);
        return transactionMapper.toResponse(transaction, entries);
    }

    /**
     * Sorts and de-duplicates account UUIDs using lowercase hex string order, which matches
     * PostgreSQL's unsigned {@code uuid} comparison ({@code ORDER BY id ASC}) across all bit
     * patterns (whereas {@link UUID#compareTo(UUID)} uses signed longs).
     */
    static List<UUID> sortAccountIdsAscending(UUID... accountIds) {
        return Arrays.stream(accountIds)
                .filter(Objects::nonNull)
                .distinct()
                .sorted(Comparator.comparing(UUID::toString))
                .toList();
    }

    static BigDecimal validateAndNormalizeAmount(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidAmountException("Amount must be strictly positive");
        }
        BigDecimal stripped = amount.stripTrailingZeros();
        if (stripped.scale() > Account.MONEY_SCALE) {
            throw new InvalidAmountException("Amount cannot have more than " + Account.MONEY_SCALE + " decimal places");
        }
        return stripped.setScale(Account.MONEY_SCALE, RoundingMode.UNNECESSARY);
    }

    static void validateDoubleEntryBalanced(List<LedgerEntry> entries) {
        if (entries == null || entries.size() < 2) {
            throw new IllegalStateException("Double-entry transaction must contain at least 2 entries");
        }
        BigDecimal debitSum = BigDecimal.ZERO.setScale(Account.MONEY_SCALE, RoundingMode.UNNECESSARY);
        BigDecimal creditSum = BigDecimal.ZERO.setScale(Account.MONEY_SCALE, RoundingMode.UNNECESSARY);
        for (LedgerEntry entry : entries) {
            if (entry.getDirection() == EntryDirection.DEBIT) {
                debitSum = debitSum.add(entry.getAmount());
            } else {
                creditSum = creditSum.add(entry.getAmount());
            }
        }
        if (debitSum.compareTo(BigDecimal.ZERO) <= 0 || debitSum.compareTo(creditSum) != 0) {
            throw new IllegalStateException(
                    "Double-entry invariant violated: debits=" + debitSum + ", credits=" + creditSum
            );
        }
    }

    private Map<UUID, Account> lockAccountsInOrder(List<UUID> sortedIds) {
        List<Account> lockedList = accountRepository.findAllByIdInOrderByIdAscForUpdate(sortedIds);
        return lockedList.stream()
                .collect(Collectors.toMap(Account::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    private TransactionResponse postBalancedDoubleEntry(
            TransactionType type,
            String idempotencyKey,
            String requestHash,
            Account debitAccount,
            Account creditAccount,
            BigDecimal amount,
            String description,
            String reference,
            LedgerUserPrincipal principal,
            String auditAction
    ) {
        BigDecimal debitBalanceAfter = debitAccount.applyDebit(amount);
        BigDecimal creditBalanceAfter = creditAccount.applyCredit(amount);

        String requestId = AuditService.currentRequestId();
        UUID txId = UUID.randomUUID();
        Transaction transaction = new Transaction(
                txId,
                principal.getUserId(),
                idempotencyKey,
                requestHash,
                type,
                TransactionStatus.POSTED,
                description,
                reference,
                null,
                requestId
        );
        Transaction savedTx = transactionRepository.save(transaction);

        List<LedgerEntry> entries = List.of(
                LedgerEntry.of(txId, debitAccount.getId(), EntryDirection.DEBIT, amount, debitBalanceAfter),
                LedgerEntry.of(txId, creditAccount.getId(), EntryDirection.CREDIT, amount, creditBalanceAfter)
        );
        validateDoubleEntryBalanced(entries);

        List<LedgerEntry> savedEntries = ledgerEntryRepository.saveAll(entries);
        accountRepository.saveAll(List.of(debitAccount, creditAccount));

        Map<String, Object> auditPayload = new LinkedHashMap<>();
        auditPayload.put("transactionId", txId.toString());
        auditPayload.put("type", type.name());
        auditPayload.put("debitAccountId", debitAccount.getId().toString());
        auditPayload.put("creditAccountId", creditAccount.getId().toString());
        auditPayload.put("amount", amount.toPlainString());
        auditPayload.put("currency", debitAccount.getCurrency());
        auditPayload.put("idempotencyKey", idempotencyKey);

        auditService.record(
                requestId,
                principal.getEmail(),
                auditAction,
                "TRANSACTION",
                txId.toString(),
                auditPayload
        );

        return transactionMapper.toResponse(savedTx, savedEntries);
    }

    private Account requireAccount(Map<UUID, Account> locked, UUID id) {
        Account account = locked.get(id);
        if (account == null) {
            throw new AccountNotFoundException("Account not found: " + id);
        }
        return account;
    }

    private void assertActive(Account account) {
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountNotActiveException(
                    "Account " + account.getId() + " is not ACTIVE (status=" + account.getStatus() + ")"
            );
        }
    }

    private void assertSameCurrency(Account a, Account b) {
        if (!a.getCurrency().equals(b.getCurrency())) {
            throw new CurrencyMismatchException(
                    "Currency mismatch between account " + a.getId() + " (" + a.getCurrency()
                            + ") and account " + b.getId() + " (" + b.getCurrency() + ")"
            );
        }
    }

    private void assertSufficientFunds(Account debitAccount, BigDecimal amount) {
        if (!debitAccount.isAllowOverdraft() && debitAccount.getCachedBalance().compareTo(amount) < 0) {
            ledgerMetrics.incrementInsufficientFunds();
            throw new InsufficientFundsException(
                    "Insufficient funds in account " + debitAccount.getId()
                            + ": available=" + debitAccount.getCachedBalance() + ", required=" + amount
            );
        }
    }

    private void enforceTransferAuthorization(Account from, Account to, LedgerUserPrincipal principal) {
        if (principal.isAdmin()) {
            return;
        }
        if (SettlementAccountService.isSystemSettlementAccount(from)
                || SettlementAccountService.isSystemSettlementAccount(to)) {
            throw new AccessDeniedException("Customers cannot transact directly on system settlement accounts");
        }
        if (!from.getOwnerId().equals(principal.getUserId())) {
            throw new AccessDeniedException("You do not have permission to transfer from account " + from.getId());
        }
    }

    private void enforceAccountOwnershipForCustomer(
            Account account,
            LedgerUserPrincipal principal,
            String operation
    ) {
        if (!principal.isAdmin() && !account.getOwnerId().equals(principal.getUserId())) {
            throw new AccessDeniedException(
                    "You do not have permission to " + operation + " account " + account.getId()
            );
        }
    }

    private String validateIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency-Key header must not be blank");
        }
        String trimmed = idempotencyKey.trim();
        if (trimmed.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new IllegalArgumentException(
                    "Idempotency-Key header must not exceed " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters"
            );
        }
        return trimmed;
    }
}
