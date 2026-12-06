package com.ledgerlock.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Shared singleton PostgreSQL 16 base class per JVM.
 * Raises {@code max_connections} to 400 so cached Spring test contexts and high-concurrency
 * thread suites can coexist in the same JVM without connection exhaustion.
 */
public abstract class AbstractPostgresOnlyIntegrationTest {

    public static final PostgreSQLContainer<?> POSTGRES;

    static {
        POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
                .withCommand("postgres", "-c", "max_connections=400");
        POSTGRES.start();
    }

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @BeforeEach
    void resetPostgresState() {
        cleanDatabase();
    }

    protected void cleanDatabase() {
        if (jdbcTemplate != null) {
            jdbcTemplate.execute(
                    "TRUNCATE TABLE ledger_entries, transactions, accounts, audit_log, reconciliation_reports RESTART IDENTITY CASCADE"
            );
            jdbcTemplate.update("""
                    DELETE FROM users u
                    WHERE NOT EXISTS (
                        SELECT 1
                        FROM user_roles ur
                        JOIN roles r ON r.id = ur.role_id
                        WHERE ur.user_id = u.id AND r.name = 'ADMIN'
                    )
                    """);
            jdbcTemplate.update("UPDATE users SET failed_login_attempts = 0, locked_until = NULL");
        }
    }
}
