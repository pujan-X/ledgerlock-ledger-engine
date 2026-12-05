package com.ledgerlock.repository;

import com.ledgerlock.domain.entity.Transaction;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, UUID> {

    Optional<Transaction> findByInitiatedByAndIdempotencyKey(UUID initiatedBy, String idempotencyKey);

    boolean existsByReversalOf(UUID reversalOf);

    /**
     * Acquires a pessimistic write lock on a transaction row so concurrent reversal
     * requests serialize and only the first can transition POSTED -> REVERSED.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Transaction t WHERE t.id = :id")
    Optional<Transaction> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Identifies any posted or reversed transactions that violate the double-entry invariant
     * (fewer than 2 ledger entries or total debits != total credits).
     */
    @Query(value = """
            SELECT t.id
            FROM transactions t
            LEFT JOIN ledger_entries le ON le.transaction_id = t.id
            WHERE t.status IN ('POSTED', 'REVERSED')
            GROUP BY t.id
            HAVING COUNT(le.id) < 2
                OR COALESCE(SUM(CASE WHEN le.direction = 'DEBIT' THEN le.amount ELSE 0 END), 0)
                   <> COALESCE(SUM(CASE WHEN le.direction = 'CREDIT' THEN le.amount ELSE 0 END), 0)
            """, nativeQuery = true)
    List<UUID> findUnbalancedTransactionIds();
}
