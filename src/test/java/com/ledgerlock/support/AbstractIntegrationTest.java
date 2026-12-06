package com.ledgerlock.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Shared singleton Testcontainers base class for all LedgerLock integration tests (*IT).
 * Reuses ONE PostgreSQL 16 container (inherited) and ONE Redis 7 container per JVM,
 * cleaning database and Redis state before each test method.
 */
public abstract class AbstractIntegrationTest extends AbstractPostgresOnlyIntegrationTest {

    public static final GenericContainer<?> REDIS;

    static {
        REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                .withExposedPorts(6379);
        REDIS.start();
    }

    @Autowired(required = false)
    private StringRedisTemplate stringRedisTemplate;

    @DynamicPropertySource
    static void registerSharedRedis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @BeforeEach
    void resetSharedRedisState() {
        cleanRedis();
    }

    protected void cleanDatabaseAndRedis() {
        cleanDatabase();
        cleanRedis();
    }

    protected void cleanRedis() {
        if (stringRedisTemplate != null && stringRedisTemplate.getConnectionFactory() != null) {
            try (var connection = stringRedisTemplate.getConnectionFactory().getConnection()) {
                connection.serverCommands().flushDb();
            } catch (RuntimeException ignored) {
                // Intentionally ignored if Redis is intentionally unreachable.
            }
        }
    }
}
