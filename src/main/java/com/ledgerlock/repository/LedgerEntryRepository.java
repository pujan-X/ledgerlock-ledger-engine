package com.ledgerlock.repository;

import com.ledgerlock.domain.entity.LedgerEntry;
import com.ledgerlock.domain.enums.EntryDirection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    Page<LedgerEntry> findByAccountIdOrderByCreatedAtDescIdDesc(UUID accountId, Pageable pageable);

    List<LedgerEntry> findByTransactionIdOrderByIdAsc(UUID transactionId);

    @Query("""
            SELECT COALESCE(
                SUM(CASE WHEN e.direction = com.ledgerlock.domain.enums.EntryDirection.CREDIT
                         THEN e.amount
                         ELSE -e.amount END),
                0
            )
            FROM LedgerEntry e
            WHERE e.accountId = :accountId
            """)
    BigDecimal computeBalanceByAccountId(@Param("accountId") UUID accountId);

    @Query("""
            SELECT e.accountId AS accountId,
                   COALESCE(
                       SUM(CASE WHEN e.direction = com.ledgerlock.domain.enums.EntryDirection.CREDIT
                                THEN e.amount
                                ELSE -e.amount END),
                       0
                   ) AS computedBalance
            FROM LedgerEntry e
            GROUP BY e.accountId
            """)
    List<AccountComputedBalance> computeAllAccountBalances();

    @Query("SELECT COALESCE(SUM(e.amount), 0) FROM LedgerEntry e WHERE e.direction = :direction")
    BigDecimal sumAmountByDirection(@Param("direction") EntryDirection direction);

    @Query("""
            SELECT COUNT(e) > 0
            FROM LedgerEntry e
            JOIN Account a ON e.accountId = a.id
            WHERE e.transactionId = :transactionId
              AND a.ownerId = :ownerId
            """)
    boolean isTransactionVisibleToOwner(@Param("transactionId") UUID transactionId, @Param("ownerId") UUID ownerId);

    interface AccountComputedBalance {
        UUID getAccountId();

        BigDecimal getComputedBalance();
    }
}
