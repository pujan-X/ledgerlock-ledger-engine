package com.ledgerlock.domain.entity;

import com.ledgerlock.domain.enums.ReconciliationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "reconciliation_reports")
public class ReconciliationReport {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, updatable = false, length = 24)
    private ReconciliationStatus status;

    @Column(name = "accounts_checked", nullable = false, updatable = false)
    private int accountsChecked;

    @Column(name = "mismatched_accounts", nullable = false, updatable = false)
    private int mismatchedAccounts;

    @Column(name = "total_discrepancy_count", nullable = false, updatable = false)
    private int totalDiscrepancyCount;

    @Column(name = "unbalanced_transactions", nullable = false, updatable = false)
    private int unbalancedTransactions;

    @Column(name = "total_debits", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal totalDebits;

    @Column(name = "total_credits", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal totalCredits;

    @Column(name = "global_balanced", nullable = false, updatable = false)
    private boolean globalBalanced;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "currency_totals", nullable = false, columnDefinition = "jsonb", updatable = false)
    private Map<String, BigDecimal> currencyTotals;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "discrepancies", nullable = false, columnDefinition = "jsonb", updatable = false)
    private List<AccountDiscrepancy> discrepancies;

    @Column(name = "triggered_by", nullable = false, updatable = false, length = 255)
    private String triggeredBy;

    @Column(name = "request_id", nullable = false, updatable = false, length = 64)
    private String requestId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected ReconciliationReport() {
    }

    public ReconciliationReport(
            UUID id,
            ReconciliationStatus status,
            int accountsChecked,
            int mismatchedAccounts,
            int totalDiscrepancyCount,
            int unbalancedTransactions,
            BigDecimal totalDebits,
            BigDecimal totalCredits,
            boolean globalBalanced,
            Map<String, BigDecimal> currencyTotals,
            List<AccountDiscrepancy> discrepancies,
            String triggeredBy,
            String requestId
    ) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.accountsChecked = accountsChecked;
        this.mismatchedAccounts = mismatchedAccounts;
        this.totalDiscrepancyCount = totalDiscrepancyCount;
        this.unbalancedTransactions = unbalancedTransactions;
        this.totalDebits = Objects.requireNonNull(totalDebits, "totalDebits must not be null")
                .setScale(Account.MONEY_SCALE, RoundingMode.UNNECESSARY);
        this.totalCredits = Objects.requireNonNull(totalCredits, "totalCredits must not be null")
                .setScale(Account.MONEY_SCALE, RoundingMode.UNNECESSARY);
        this.globalBalanced = globalBalanced;
        this.currencyTotals = currencyTotals == null ? Map.of() : Map.copyOf(currencyTotals);
        this.discrepancies = discrepancies == null ? List.of() : List.copyOf(discrepancies);
        this.triggeredBy = Objects.requireNonNull(triggeredBy, "triggeredBy must not be null");
        this.requestId = Objects.requireNonNull(requestId, "requestId must not be null");
    }

    @PrePersist
    protected void onCreate() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
        if (this.createdAt == null) {
            this.createdAt = OffsetDateTime.now(ZoneOffset.UTC);
        }
    }

    public UUID getId() {
        return id;
    }

    public ReconciliationStatus getStatus() {
        return status;
    }

    public int getAccountsChecked() {
        return accountsChecked;
    }

    public int getMismatchedAccounts() {
        return mismatchedAccounts;
    }

    public int getTotalDiscrepancyCount() {
        return totalDiscrepancyCount;
    }

    public int getUnbalancedTransactions() {
        return unbalancedTransactions;
    }

    public BigDecimal getTotalDebits() {
        return totalDebits;
    }

    public BigDecimal getTotalCredits() {
        return totalCredits;
    }

    public boolean isGlobalBalanced() {
        return globalBalanced;
    }

    public Map<String, BigDecimal> getCurrencyTotals() {
        return currencyTotals == null ? Map.of() : Collections.unmodifiableMap(currencyTotals);
    }

    public List<AccountDiscrepancy> getDiscrepancies() {
        return discrepancies == null ? List.of() : Collections.unmodifiableList(discrepancies);
    }

    public String getTriggeredBy() {
        return triggeredBy;
    }

    public String getRequestId() {
        return requestId;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
