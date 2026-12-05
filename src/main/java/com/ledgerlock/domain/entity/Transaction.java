package com.ledgerlock.domain.entity;

import com.ledgerlock.domain.enums.TransactionStatus;
import com.ledgerlock.domain.enums.TransactionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(
        name = "transactions",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_transactions_initiated_by_idempotency_key",
                columnNames = {"initiated_by", "idempotency_key"}
        )
)
public class Transaction {

    @Id
    private UUID id;

    @Column(name = "initiated_by", nullable = false, updatable = false)
    private UUID initiatedBy;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, updatable = false, length = 64)
    private String requestHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false, length = 20)
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TransactionStatus status;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "reference", length = 128)
    private String reference;

    @Column(name = "reversal_of", updatable = false)
    private UUID reversalOf;

    @Column(name = "request_id", nullable = false, updatable = false, length = 64)
    private String requestId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected Transaction() {
    }

    public Transaction(
            UUID id,
            UUID initiatedBy,
            String idempotencyKey,
            String requestHash,
            TransactionType type,
            TransactionStatus status,
            String description,
            String reference,
            UUID reversalOf,
            String requestId
    ) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.initiatedBy = Objects.requireNonNull(initiatedBy, "initiatedBy must not be null");
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        this.requestHash = Objects.requireNonNull(requestHash, "requestHash must not be null");
        this.type = Objects.requireNonNull(type, "type must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.description = description;
        this.reference = reference;
        this.reversalOf = reversalOf;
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

    public void markReversed() {
        if (this.status != TransactionStatus.POSTED) {
            throw new IllegalStateException("Only POSTED transactions can be marked REVERSED, current=" + this.status);
        }
        this.status = TransactionStatus.REVERSED;
    }

    public UUID getId() {
        return id;
    }

    public UUID getInitiatedBy() {
        return initiatedBy;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public TransactionType getType() {
        return type;
    }

    public TransactionStatus getStatus() {
        return status;
    }

    public String getDescription() {
        return description;
    }

    public String getReference() {
        return reference;
    }

    public UUID getReversalOf() {
        return reversalOf;
    }

    public String getRequestId() {
        return requestId;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
