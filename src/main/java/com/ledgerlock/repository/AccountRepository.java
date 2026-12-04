package com.ledgerlock.repository;

import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.domain.enums.AccountType;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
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
