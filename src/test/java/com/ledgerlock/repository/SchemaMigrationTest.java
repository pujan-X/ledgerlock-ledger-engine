package com.ledgerlock.repository;

import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.domain.entity.LedgerEntry;
import com.ledgerlock.domain.entity.Role;
import com.ledgerlock.domain.entity.Transaction;
import com.ledgerlock.domain.entity.User;
import com.ledgerlock.domain.enums.AccountType;
import com.ledgerlock.domain.enums.EntryDirection;
import com.ledgerlock.domain.enums.TransactionStatus;
import com.ledgerlock.domain.enums.TransactionType;
import com.ledgerlock.domain.enums.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class SchemaMigrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void flywaySchemaAndTriggersEnforceImmutabilityAndDoubleEntry() {
        Role customerRole = roleRepository.findByName(UserRole.CUSTOMER).orElseThrow();

        UUID ownerId = UUID.randomUUID();
        User owner = new User(ownerId, "alice@ledgerlock.dev", "Alice", "$2a$10$hash", Set.of(customerRole));
        userRepository.save(owner);

        Account source = accountRepository.save(
                new Account(UUID.randomUUID(), ownerId, "Clearing", AccountType.ASSET, "USD", true)
        );
        Account target = accountRepository.save(
                new Account(UUID.randomUUID(), ownerId, "Alice Wallet", AccountType.CUSTOMER_WALLET, "USD", false)
        );

        UUID txId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            transactionRepository.save(new Transaction(
                    txId,
                    ownerId,
                    "idem-" + txId,
                    "hash-abc",
                    TransactionType.DEPOSIT,
                    TransactionStatus.POSTED,
                    "Initial deposit",
                    "REF-001",
                    null,
                    "req-001"
            ));
            ledgerEntryRepository.save(LedgerEntry.of(
                    txId, source.getId(), EntryDirection.DEBIT, new BigDecimal("100.00"), new BigDecimal("-100.00")
            ));
            ledgerEntryRepository.save(LedgerEntry.of(
                    txId, target.getId(), EntryDirection.CREDIT, new BigDecimal("100.00"), new BigDecimal("100.00")
            ));
        });

        assertThat(ledgerEntryRepository.computeBalanceByAccountId(target.getId()))
                .isEqualByComparingTo("100.0000");

        // Trigger must reject UPDATE and DELETE on ledger_entries
        assertThatThrownBy(() -> jdbcTemplate.update("UPDATE ledger_entries SET amount = 999.0000 WHERE transaction_id = ?", txId))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM ledger_entries WHERE transaction_id = ?", txId))
                .hasMessageContaining("append-only");

        // Deferred constraint trigger must reject unbalanced transaction on commit
        UUID badTxId = UUID.randomUUID();
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            transactionRepository.save(new Transaction(
                    badTxId,
                    ownerId,
                    "idem-" + badTxId,
                    "hash-bad",
                    TransactionType.TRANSFER,
                    TransactionStatus.POSTED,
                    "Unbalanced",
                    null,
                    null,
                    "req-bad"
            ));
            ledgerEntryRepository.save(LedgerEntry.of(
                    badTxId, target.getId(), EntryDirection.CREDIT, new BigDecimal("50.00"), new BigDecimal("150.00")
            ));
        })).hasMessageContaining("Double-entry invariant violated");
    }
}
