package com.ledgerlock.service;

import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.domain.entity.LedgerEntry;
import com.ledgerlock.domain.enums.AccountType;
import com.ledgerlock.dto.request.CreateAccountRequest;
import com.ledgerlock.dto.response.AccountResponse;
import com.ledgerlock.dto.response.BalanceResponse;
import com.ledgerlock.dto.response.LedgerEntryResponse;
import com.ledgerlock.dto.response.PageResponse;
import com.ledgerlock.exception.AccountNotFoundException;
import com.ledgerlock.exception.InvalidCurrencyException;
import com.ledgerlock.exception.ResourceNotFoundException;
import com.ledgerlock.mapper.AccountMapper;
import com.ledgerlock.mapper.TransactionMapper;
import com.ledgerlock.repository.AccountRepository;
import com.ledgerlock.repository.LedgerEntryRepository;
import com.ledgerlock.repository.UserRepository;
import com.ledgerlock.security.LedgerUserPrincipal;
import com.ledgerlock.util.PaginationUtils;
import com.ledgerlock.validation.IsoCurrencyValidator;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class AccountService {

    private static final Set<String> ALLOWED_ACCOUNT_SORT_FIELDS =
            Set.of("createdAt", "name", "currency", "type", "status", "cachedBalance");
    private static final Set<String> ALLOWED_ENTRY_SORT_FIELDS =
            Set.of("createdAt", "id", "amount", "direction");

    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final AuditService auditService;
    private final AccountMapper accountMapper;
    private final TransactionMapper transactionMapper;

    public AccountService(
            AccountRepository accountRepository,
            UserRepository userRepository,
            LedgerEntryRepository ledgerEntryRepository,
            AuditService auditService,
            AccountMapper accountMapper,
            TransactionMapper transactionMapper
    ) {
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.auditService = auditService;
        this.accountMapper = accountMapper;
        this.transactionMapper = transactionMapper;
    }

    @Transactional
    public AccountResponse createAccount(CreateAccountRequest request, LedgerUserPrincipal principal) {
        validateAccountTypePermission(request.type(), principal);
        UUID targetOwnerId = resolveTargetOwner(request.ownerId(), principal);
        validateCurrency(request.currency());
        validateOverdraftPermission(request, principal);

        String normalizedCurrency = request.currency().trim().toUpperCase();
        Account account = new Account(
                UUID.randomUUID(),
                targetOwnerId,
                request.name().trim(),
                request.type(),
                normalizedCurrency,
                request.allowOverdraft()
        );
        Account saved = accountRepository.save(account);

        Map<String, Object> auditPayload = new LinkedHashMap<>();
        auditPayload.put("accountId", saved.getId().toString());
        auditPayload.put("ownerId", saved.getOwnerId().toString());
        auditPayload.put("name", saved.getName());
        auditPayload.put("type", saved.getType().name());
        auditPayload.put("currency", saved.getCurrency());
        auditPayload.put("allowOverdraft", saved.isAllowOverdraft());

        auditService.record(
                principal.getEmail(),
                "ACCOUNT_CREATED",
                "ACCOUNT",
                saved.getId().toString(),
                auditPayload
        );

        return accountMapper.toResponse(saved);
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccount(UUID accountId, LedgerUserPrincipal principal) {
        Account account = loadAndAuthorizeAccount(accountId, principal);
        return accountMapper.toResponse(account);
    }

    @Transactional(readOnly = true)
    public PageResponse<LedgerEntryResponse> getAccountEntries(
            UUID accountId,
            Pageable pageable,
            LedgerUserPrincipal principal
    ) {
        loadAndAuthorizeAccount(accountId, principal);
        Pageable sanitized = PaginationUtils.sanitize(
                pageable,
                ALLOWED_ENTRY_SORT_FIELDS,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );
        Pageable unsortedPage = PageRequest.of(sanitized.getPageNumber(), sanitized.getPageSize());
        Page<LedgerEntry> page = ledgerEntryRepository.findByAccountIdOrderByCreatedAtDescIdDesc(accountId, unsortedPage);
        return PageResponse.from(page.map(transactionMapper::toEntryResponse));
    }

    @Transactional(readOnly = true)
    public BalanceResponse getAccountBalance(UUID accountId, String mode, LedgerUserPrincipal principal) {
        Account account = loadAndAuthorizeAccount(accountId, principal);
        String normalizedMode = (mode == null || mode.isBlank()) ? "cached" : mode.trim().toLowerCase();

        BigDecimal balance;
        switch (normalizedMode) {
            case "cached" -> balance = account.getCachedBalance();
            case "computed" -> balance = ledgerEntryRepository.computeBalanceByAccountId(accountId)
                    .setScale(Account.MONEY_SCALE, RoundingMode.UNNECESSARY);
            default -> throw new IllegalArgumentException(
                    "Invalid balance mode '" + mode + "'. Supported modes: cached, computed"
            );
        }

        return new BalanceResponse(
                account.getId(),
                account.getCurrency(),
                balance,
                normalizedMode,
                OffsetDateTime.now(ZoneOffset.UTC)
        );
    }

    private Account loadAndAuthorizeAccount(UUID accountId, LedgerUserPrincipal principal) {
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + accountId));

        if (!principal.isAdmin() && !account.getOwnerId().equals(principal.getUserId())) {
            throw new AccessDeniedException("You do not have permission to access account " + accountId);
        }
        return account;
    }

    @Transactional(readOnly = true)
    public PageResponse<AccountResponse> listAccounts(Pageable pageable, LedgerUserPrincipal principal) {
        Pageable sanitized = PaginationUtils.sanitize(
                pageable,
                ALLOWED_ACCOUNT_SORT_FIELDS,
                Sort.by(Sort.Order.desc("createdAt"))
        );
        Page<Account> page = principal.isAdmin()
                ? accountRepository.findAll(sanitized)
                : accountRepository.findByOwnerId(principal.getUserId(), sanitized);
        return PageResponse.from(page.map(accountMapper::toResponse));
    }

    private UUID resolveTargetOwner(UUID requestedOwnerId, LedgerUserPrincipal principal) {
        if (requestedOwnerId == null) {
            return principal.getUserId();
        }
        if (!principal.isAdmin() && !requestedOwnerId.equals(principal.getUserId())) {
            throw new AccessDeniedException("Customers can only create accounts for themselves");
        }
        if (!userRepository.existsById(requestedOwnerId)) {
            throw new ResourceNotFoundException("Owner user not found: " + requestedOwnerId);
        }
        return requestedOwnerId;
    }

    private void validateCurrency(String currency) {
        if (!IsoCurrencyValidator.isValidIso4217(currency)) {
            throw new InvalidCurrencyException("Invalid ISO 4217 currency code: " + currency);
        }
    }

    private void validateAccountTypePermission(AccountType type, LedgerUserPrincipal principal) {
        if (!principal.isAdmin() && type != AccountType.CUSTOMER_WALLET) {
            throw new AccessDeniedException("Customers can only create CUSTOMER_WALLET accounts");
        }
    }

    private void validateOverdraftPermission(CreateAccountRequest request, LedgerUserPrincipal principal) {
        if (!request.allowOverdraft()) {
            return;
        }
        if (!principal.isAdmin()) {
            throw new AccessDeniedException("Only administrators may enable overdraft on an account");
        }
        if (request.type() == AccountType.CUSTOMER_WALLET || request.type() == AccountType.REVENUE) {
            throw new IllegalArgumentException(
                    "Account type " + request.type() + " does not permit overdraft"
            );
        }
    }
}
