package com.ledgerlock.repository;

import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.domain.enums.AccountType;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    Page<Account> findByOwnerId(UUID ownerId, Pageable pageable);

    Optional<Account> findFirstByTypeAndCurrencyAndAllowOverdraftTrue(AccountType type, String currency);

    /**
     * Scalar projection used to discover an account's immutable currency without loading the
     * Account entity into Hibernate's first-level cache prior to acquiring PESSIMISTIC_WRITE.
     */
    @Query("SELECT a.currency FROM Account a WHERE a.id = :id")
    Optional<String> findCurrencyById(@Param("id") UUID id);

    /**
     * Inserts the per-currency system settlement account idempotently using PostgreSQL
     * ON CONFLICT DO NOTHING so concurrent first-time deposits/withdrawals never race or
     * poison the caller's transaction.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            INSERT INTO accounts (id, owner_id, name, type, currency, cached_balance, allow_overdraft, status, created_at, version)
            VALUES (:id, :ownerId, :name, 'ASSET', :currency, 0.0000, TRUE, 'ACTIVE', NOW(), 0)
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int insertSystemSettlementIfAbsent(
            @Param("id") UUID id,
            @Param("ownerId") UUID ownerId,
            @Param("name") String name,
            @Param("currency") String currency
    );

    /**
     * Acquires a pessimistic write lock (SELECT ... FOR UPDATE) on a single account.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.id = :id")
    Optional<Account> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Acquires pessimistic write locks on multiple accounts strictly ordered by account ID ascending.
     * Consistent lock ordering prevents circular wait deadlocks under concurrent transfers.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.id IN :ids ORDER BY a.id ASC")
    List<Account> findAllByIdInOrderByIdAscForUpdate(@Param("ids") Collection<UUID> ids);
}
