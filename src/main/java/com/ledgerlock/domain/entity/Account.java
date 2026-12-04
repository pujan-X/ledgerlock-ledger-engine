package com.ledgerlock.domain.entity;

import com.ledgerlock.domain.enums.AccountStatus;
import com.ledgerlock.domain.enums.AccountType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "accounts")
public class Account {

    public static final int MONEY_SCALE = 4;

    @Id
    private UUID id;

    @Column(name = "owner_id", nullable = false, updatable = false)
    private UUID ownerId;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false, length = 32)
    private AccountType type;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "cached_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal cachedBalance;

    @Column(name = "allow_overdraft", nullable = false)
    private boolean allowOverdraft;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AccountStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected Account() {
    }

    public Account(
            UUID id,
            UUID ownerId,
            String name,
            AccountType type,
            String currency,
            boolean allowOverdraft
    ) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId must not be null");
        this.name = Objects.requireNonNull(name, "name must not be null").trim();
        this.type = Objects.requireNonNull(type, "type must not be null");
        this.currency = normalizeCurrency(currency);
        this.cachedBalance = BigDecimal.ZERO.setScale(MONEY_SCALE, RoundingMode.UNNECESSARY);
        this.allowOverdraft = allowOverdraft;
        this.status = AccountStatus.ACTIVE;
    }

    @PrePersist
    protected void onCreate() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
        if (this.createdAt == null) {
            this.createdAt = OffsetDateTime.now(ZoneOffset.UTC);
        }
        if (this.cachedBalance == null) {
            this.cachedBalance = BigDecimal.ZERO.setScale(MONEY_SCALE, RoundingMode.UNNECESSARY);
        }
        if (this.status == null) {
            this.status = AccountStatus.ACTIVE;
        }
    }

    /**
     * Applies a credit (+amount) to the cached balance inside a locked transaction.
     *
     * @return the new balance after the credit
     */
    public BigDecimal applyCredit(BigDecimal amount) {
        BigDecimal normalized = normalizePositiveAmount(amount);
        this.cachedBalance = this.cachedBalance.add(normalized)
                .setScale(MONEY_SCALE, RoundingMode.UNNECESSARY);
        return this.cachedBalance;
    }

    /**
     * Applies a debit (-amount) to the cached balance inside a locked transaction.
     * Enforces the non-negative balance invariant unless overdraft is explicitly allowed.
     *
     * @return the new balance after the debit
     */
    public BigDecimal applyDebit(BigDecimal amount) {
        BigDecimal normalized = normalizePositiveAmount(amount);
        BigDecimal nextBalance = this.cachedBalance.subtract(normalized)
                .setScale(MONEY_SCALE, RoundingMode.UNNECESSARY);
        if (!this.allowOverdraft && nextBalance.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalStateException(
                    "Insufficient funds in account " + this.id + ": current=" + this.cachedBalance + ", debit=" + normalized
            );
        }
        this.cachedBalance = nextBalance;
        return this.cachedBalance;
    }

    public static BigDecimal normalizePositiveAmount(BigDecimal amount) {
        Objects.requireNonNull(amount, "amount must not be null");
        BigDecimal normalized = amount.setScale(MONEY_SCALE, RoundingMode.UNNECESSARY);
        if (normalized.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Amount must be strictly positive, got: " + amount);
        }
        return normalized;
    }

    private static String normalizeCurrency(String currency) {
        Objects.requireNonNull(currency, "currency must not be null");
        String upper = currency.trim().toUpperCase();
        if (!upper.matches("^[A-Z]{3}$")) {
            throw new IllegalArgumentException("Currency must be a 3-letter ISO-4217 code, got: " + currency);
        }
        return upper;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getName() {
        return name;
    }

    public AccountType getType() {
        return type;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getCachedBalance() {
        return cachedBalance;
    }

    public boolean isAllowOverdraft() {
        return allowOverdraft;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public void setStatus(AccountStatus status) {
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public Long getVersion() {
        return version;
    }
}
