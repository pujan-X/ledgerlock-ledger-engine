package com.ledgerlock.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Scheduled reconciliation runner guarded by a Redis {@code SET NX} distributed lock so only one
 * application instance executes each scheduled cycle. Skips the run gracefully if Redis is unavailable.
 */
@Component
@ConditionalOnProperty(name = "ledgerlock.reconciliation.enabled", havingValue = "true", matchIfMissing = true)
public class ReconciliationScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationScheduler.class);
    private static final String LOCK_KEY = "lock:reconciliation:scheduled";
    private static final Duration LOCK_TTL = Duration.ofMinutes(10);
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class
    );

    private final StringRedisTemplate redisTemplate;
    private final ReconciliationService reconciliationService;

    public ReconciliationScheduler(
            StringRedisTemplate redisTemplate,
            ReconciliationService reconciliationService
    ) {
        this.redisTemplate = redisTemplate;
        this.reconciliationService = reconciliationService;
    }

    @Scheduled(cron = "${ledgerlock.reconciliation.cron:0 0 * * * *}")
    public void runScheduledReconciliation() {
        String lockToken = UUID.randomUUID().toString();
        boolean acquired;
        try {
            acquired = Boolean.TRUE.equals(
                    redisTemplate.opsForValue().setIfAbsent(LOCK_KEY, lockToken, LOCK_TTL)
            );
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable; skipping scheduled reconciliation run", ex);
            return;
        }

        if (!acquired) {
            log.debug("Another instance holds scheduled reconciliation lock; skipping");
            return;
        }

        MDC.put("requestId", UUID.randomUUID().toString());
        try {
            reconciliationService.runReconciliation("SCHEDULED_JOB");
        } finally {
            MDC.clear();
            try {
                redisTemplate.execute(UNLOCK_SCRIPT, List.of(LOCK_KEY), lockToken);
            } catch (DataAccessException ex) {
                log.warn("Failed to release scheduled reconciliation lock cleanly", ex);
            }
        }
    }
}
