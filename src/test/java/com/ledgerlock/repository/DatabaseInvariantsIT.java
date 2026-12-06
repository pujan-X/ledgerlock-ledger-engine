package com.ledgerlock.repository;

import com.ledgerlock.domain.enums.AccountType;
import com.ledgerlock.domain.enums.EntryDirection;
import com.ledgerlock.domain.enums.TransactionStatus;
import com.ledgerlock.domain.enums.TransactionType;
import com.ledgerlock.support.AbstractIntegrationTest;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies PostgreSQL-level safety guarantees independent of Java application logic:
 * deferred double-entry balance trigger, append-only ledger_entries/audit_log triggers,
 * non-overdraft CHECK constraint, and empty-DB Flyway V1..latest migration + Hibernate validation.
 */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ledgerlock.admin.seed.email=admin.db@ledgerlock.dev",
        "ledgerlock.admin.seed.password=AdminStrongPass123!",
        "ledgerlock.admin.seed.full-name=DB Invariant Admin"
})
class DatabaseInvariantsIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private LocalContainerEntityManagerFactoryBean entityManagerFactory;

    @Test
    void deferredTriggerRejectsDirectSqlInsertOfUnbalancedEntriesAtCommit() {
        UUID ownerId = findAdminId();
        UUID accountId = insertRawAccount(ownerId, "Unbalanced Target", AccountType.CUSTOMER_WALLET, false);
        UUID txId = UUID.randomUUID();

        // Single-leg raw SQL insert: tolerated mid-transaction, rejected at COMMIT by DEFERRABLE INITIALLY DEFERRED trigger
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                    INSERT INTO transactions (id, initiated_by, idempotency_key, request_hash, type, status, request_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    txId, ownerId, "db-unbal-" + txId, "hash-unbal",
                    TransactionType.DEPOSIT.name(), TransactionStatus.POSTED.name(), "req-unbal");
            jdbcTemplate.update("""
                    INSERT INTO ledger_entries (transaction_id, account_id, direction, amount, balance_after)
                    VALUES (?, ?, ?, 50.0000, 50.0000)
                    """,
                    txId, accountId, EntryDirection.CREDIT.name());
        })).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("Double-entry invariant violated");

        // Transaction must have been rolled back completely
        Integer txCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transactions WHERE id = ?", Integer.class, txId
        );
        assertThat(txCount).isZero();
    }

    @Test
    void appendOnlyTriggersRejectUpdateAndDeleteOnLedgerEntriesAndAuditLog() {
        UUID ownerId = findAdminId();
        UUID settlementId = insertRawAccount(ownerId, "DB Settlement", AccountType.ASSET, true);
        UUID walletId = insertRawAccount(ownerId, "DB Wallet", AccountType.CUSTOMER_WALLET, false);
        UUID txId = UUID.randomUUID();

        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                    INSERT INTO transactions (id, initiated_by, idempotency_key, request_hash, type, status, request_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    txId, ownerId, "db-imm-" + txId, "hash-imm",
                    TransactionType.DEPOSIT.name(), TransactionStatus.POSTED.name(), "req-imm");
            jdbcTemplate.update("""
                    INSERT INTO ledger_entries (transaction_id, account_id, direction, amount, balance_after)
                    VALUES (?, ?, 'DEBIT', 25.0000, -25.0000)
                    """, txId, settlementId);
            jdbcTemplate.update("""
                    INSERT INTO ledger_entries (transaction_id, account_id, direction, amount, balance_after)
                    VALUES (?, ?, 'CREDIT', 25.0000, 25.0000)
                    """, txId, walletId);
            jdbcTemplate.update("""
                    INSERT INTO audit_log (request_id, actor, action, entity, entity_id, payload)
                    VALUES ('req-imm', ?, 'DB_TEST', 'TRANSACTION', ?, '{}'::jsonb)
                    """, ownerId.toString(), txId.toString());
        });

        assertThatThrownBy(() ->
                jdbcTemplate.update("UPDATE ledger_entries SET amount = 999.0000 WHERE transaction_id = ?", txId))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() ->
                jdbcTemplate.update("DELETE FROM ledger_entries WHERE transaction_id = ?", txId))
                .hasMessageContaining("append-only");

        assertThatThrownBy(() ->
                jdbcTemplate.update("UPDATE audit_log SET action = 'TAMPERED' WHERE request_id = 'req-imm'"))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() ->
                jdbcTemplate.update("DELETE FROM audit_log WHERE request_id = 'req-imm'"))
                .hasMessageContaining("append-only");
    }

    @Test
    void checkConstraintBlocksNegativeBalanceOnNonOverdraftAccountViaRawSql() {
        UUID ownerId = findAdminId();
        UUID walletId = insertRawAccount(ownerId, "Strict NonOverdraft", AccountType.CUSTOMER_WALLET, false);

        assertThatThrownBy(() ->
                jdbcTemplate.update("UPDATE accounts SET cached_balance = -0.0001 WHERE id = ?", walletId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_accounts_no_negative_balance");

        // Overdraft-enabled settlement account is permitted to go negative
        UUID settlementId = insertRawAccount(ownerId, "Overdraft Allowed", AccountType.ASSET, true);
        int updated = jdbcTemplate.update("UPDATE accounts SET cached_balance = -100.0000 WHERE id = ?", settlementId);
        assertThat(updated).isEqualTo(1);
    }

    @Test
    void flywayV1ThroughLatestAppliesCleanlyFromEmptyDatabaseAndPassesHibernateValidate() throws Exception {
        String emptyDbName = "ledgerlock_fresh_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String baseJdbc = POSTGRES.getJdbcUrl();
        String freshJdbc = baseJdbc.substring(0, baseJdbc.lastIndexOf('/') + 1) + emptyDbName;

        try (Connection adminConn = DriverManager.getConnection(
                baseJdbc, POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement stmt = adminConn.createStatement()) {
            stmt.execute("CREATE DATABASE " + emptyDbName);
        }

        try {
            Flyway flyway = Flyway.configure()
                    .dataSource(freshJdbc, POSTGRES.getUsername(), POSTGRES.getPassword())
                    .locations("classpath:db/migration")
                    .load();
            flyway.migrate();

            MigrationInfo[] applied = flyway.info().applied();
            assertThat(applied).hasSize(6);
            assertThat(List.of(applied))
                    .allSatisfy(info -> assertThat(info.getState()).isEqualTo(MigrationState.SUCCESS));

            // Validate every JPA entity against the freshly migrated empty database using Hibernate SchemaValidator
            StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                    .applySettings(Map.of(
                            "hibernate.connection.url", freshJdbc,
                            "hibernate.connection.username", POSTGRES.getUsername(),
                            "hibernate.connection.password", POSTGRES.getPassword(),
                            "hibernate.connection.driver_class", "org.postgresql.Driver",
                            "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect",
                            "hibernate.hbm2ddl.auto", "validate"
                    ))
                    .build();
            try {
                MetadataSources sources = new MetadataSources(registry);
                entityManagerFactory.getNativeEntityManagerFactory()
                        .getMetamodel()
                        .getEntities()
                        .forEach(entityType -> sources.addAnnotatedClass(entityType.getJavaType()));
                try (SessionFactory sf = sources.buildMetadata().buildSessionFactory()) {
                    assertThat(sf.isOpen()).isTrue();
                }
            } finally {
                StandardServiceRegistryBuilder.destroy(registry);
            }
        } finally {
            try (Connection adminConn = DriverManager.getConnection(
                    baseJdbc, POSTGRES.getUsername(), POSTGRES.getPassword());
                 Statement stmt = adminConn.createStatement()) {
                stmt.execute("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '"
                        + emptyDbName + "' AND pid <> pg_backend_pid()");
                stmt.execute("DROP DATABASE IF EXISTS " + emptyDbName);
            }
        }
    }

    private UUID findAdminId() {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE email = 'admin.db@ledgerlock.dev'",
                UUID.class
        );
    }

    private UUID insertRawAccount(UUID ownerId, String name, AccountType type, boolean allowOverdraft) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO accounts (id, owner_id, name, type, currency, cached_balance, allow_overdraft, status, version)
                VALUES (?, ?, ?, ?, 'USD', 0.0000, ?, 'ACTIVE', 0)
                """, id, ownerId, name, type.name(), allowOverdraft);
        return id;
    }
}
