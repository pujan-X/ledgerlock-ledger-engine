package com.ledgerlock.service;

import com.ledgerlock.config.AdminSeedProperties;
import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.repository.AccountRepository;
import com.ledgerlock.repository.UserRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * Manages the per-currency system settlement account (type ASSET, owned by the seeded ADMIN,
 * allow_overdraft=true). Deposits debit this account and withdrawals credit it, so its balance
 * reflects net customer inflows/outflows and is negative by design whenever total customer
 * deposits exceed total withdrawals.
 */
@Service
public class SettlementAccountService {

    public static final String SETTLEMENT_NAME_PREFIX = "SYSTEM_SETTLEMENT_";

    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final AdminSeedProperties adminSeedProperties;

    public SettlementAccountService(
            AccountRepository accountRepository,
            UserRepository userRepository,
            AdminSeedProperties adminSeedProperties
    ) {
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.adminSeedProperties = adminSeedProperties;
    }

    public static UUID settlementAccountId(String currency) {
        String normalized = Objects.requireNonNull(currency, "currency must not be null")
                .trim()
                .toUpperCase();
        return UUID.nameUUIDFromBytes((SETTLEMENT_NAME_PREFIX + normalized).getBytes(StandardCharsets.UTF_8));
    }

    public static boolean isSystemSettlementAccount(Account account) {
        if (account == null) {
            return false;
        }
        return account.getName().startsWith(SETTLEMENT_NAME_PREFIX)
                || account.getId().equals(settlementAccountId(account.getCurrency()));
    }

    /**
     * Lazily and race-safely provisions the system settlement account for {@code currency} inside
     * an independent REQUIRES_NEW transaction using PostgreSQL ON CONFLICT DO NOTHING so concurrent
     * first-time deposits/withdrawals neither create duplicates nor poison the caller's transaction.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID getOrCreateSettlementAccountId(String currency) {
        String normalized = currency.trim().toUpperCase();
        UUID settlementId = settlementAccountId(normalized);
        if (accountRepository.existsById(settlementId)) {
            return settlementId;
        }

        UUID adminOwnerId = resolveAdminOwnerId();
        accountRepository.insertSystemSettlementIfAbsent(
                settlementId,
                adminOwnerId,
                SETTLEMENT_NAME_PREFIX + normalized,
                normalized
        );
        return settlementId;
    }

    private UUID resolveAdminOwnerId() {
        if (adminSeedProperties.email() != null && !adminSeedProperties.email().isBlank()) {
            var seededAdmin = userRepository.findByEmailIgnoreCase(adminSeedProperties.email().trim());
            if (seededAdmin.isPresent()) {
                return seededAdmin.get().getId();
            }
        }
        return userRepository.findAdminUserIds(PageRequest.of(0, 1)).stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "No ADMIN user available to own system settlement account"
                ));
    }
}

