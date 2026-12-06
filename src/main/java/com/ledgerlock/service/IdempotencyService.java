package com.ledgerlock.service;

import com.ledgerlock.config.IdempotencyProperties;
import com.ledgerlock.domain.entity.LedgerEntry;
import com.ledgerlock.domain.entity.Transaction;
import com.ledgerlock.dto.response.TransactionResponse;
import com.ledgerlock.exception.IdempotencyConflictException;
import com.ledgerlock.exception.IdempotencyKeyReusedException;
import com.ledgerlock.exception.InvalidIdempotencyKeyException;
import com.ledgerlock.exception.TransactionAlreadyReversedException;
import com.ledgerlock.mapper.TransactionMapper;
import com.ledgerlock.metrics.LedgerMetrics;
import com.ledgerlock.repository.LedgerEntryRepository;
import com.ledgerlock.repository.TransactionRepository;
import com.ledgerlock.util.LogMasker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Dual-layer idempotency coordinator combining a Redis {@code SET NX} fast path with PostgreSQL's
 * {@code UNIQUE (initiated_by, idempotency_key)} constraint as the authoritative source of truth.
 *
 * <p>Redis key format: {@code idem:{userId}:{key}}.
 * Values are either {@code IN_PROGRESS|<hash>} or {@code COMPLETED|<hash>|<transactionId>}.
 * If Redis is unavailable or errors, warnings are logged and execution falls through cleanly to
 * PostgreSQL so Redis outages never cause failed requests or duplicate transactions.
 */
@Service
public class IdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);
    private static final String REDIS_KEY_PREFIX = "idem:";
    private static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final Duration IN_PROGRESS_TTL = Duration.ofSeconds(60);
    public static final Pattern IDEMPOTENCY_KEY_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{3,64}$");

    private final StringRedisTemplate redisTemplate;
    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final TransactionMapper transactionMapper;
    private final TransactionTemplate readOnlyTxTemplate;
    private final Duration completedTtl;
    private final LedgerMetrics ledgerMetrics;

    public IdempotencyService(
            StringRedisTemplate redisTemplate,
            TransactionRepository transactionRepository,
            LedgerEntryRepository ledgerEntryRepository,
            TransactionMapper transactionMapper,
            PlatformTransactionManager transactionManager,
            IdempotencyProperties properties,
            LedgerMetrics ledgerMetrics
    ) {
        this.redisTemplate = redisTemplate;
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.transactionMapper = transactionMapper;
        this.readOnlyTxTemplate = new TransactionTemplate(transactionManager);
        this.readOnlyTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readOnlyTxTemplate.setReadOnly(true);
        this.completedTtl = Duration.ofHours(properties.ttlHours());
        this.ledgerMetrics = ledgerMetrics;
    }

    public IdempotentResult<TransactionResponse> execute(
            UUID userId,
            String rawIdempotencyKey,
            String requestHash,
            Supplier<TransactionResponse> operation
    ) {
        IdempotentResult<TransactionResponse> result = executeInternal(userId, rawIdempotencyKey, requestHash, operation);
        if (result.replayed()) {
            ledgerMetrics.incrementIdempotentReplays();
        }
        return result;
    }

    private IdempotentResult<TransactionResponse> executeInternal(
            UUID userId,
            String rawIdempotencyKey,
            String requestHash,
            Supplier<TransactionResponse> operation
    ) {
        String key = validateKey(rawIdempotencyKey);
        String redisKey = REDIS_KEY_PREFIX + userId + ":" + key;

        boolean acquiredRedisLock = false;
        try {
            Boolean acquired = redisTemplate.opsForValue()
                    .setIfAbsent(redisKey, STATUS_IN_PROGRESS + "|" + requestHash, IN_PROGRESS_TTL);
            if (Boolean.TRUE.equals(acquired)) {
                acquiredRedisLock = true;
            } else {
                Optional<IdempotentResult<TransactionResponse>> replay = inspectExistingRedisState(
                        redisKey, userId, key, requestHash
                );
                if (replay.isPresent()) {
                    return replay.get();
                }
                // Key expired between SET NX and GET; try acquiring once more
                Boolean reacquired = redisTemplate.opsForValue()
                        .setIfAbsent(redisKey, STATUS_IN_PROGRESS + "|" + requestHash, IN_PROGRESS_TTL);
                if (Boolean.TRUE.equals(reacquired)) {
                    acquiredRedisLock = true;
                } else {
                    Optional<IdempotentResult<TransactionResponse>> secondReplay = inspectExistingRedisState(
                            redisKey, userId, key, requestHash
                    );
                    if (secondReplay.isPresent()) {
                        return secondReplay.get();
                    }
                }
            }
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during idempotency check for user={}; falling back to PostgreSQL",
                    LogMasker.maskId(userId), ex);
            acquiredRedisLock = false;
        }

        // Fallback / expired-TTL check against authoritative PostgreSQL state before running operation
        if (!acquiredRedisLock) {
            Optional<IdempotentResult<TransactionResponse>> existingInDb = findExistingInDb(userId, key, requestHash);
            if (existingInDb.isPresent()) {
                return existingInDb.get();
            }
        }

        try {
            TransactionResponse created = operation.get();
            cacheCompletedBestEffort(redisKey, requestHash, created.id());
            return IdempotentResult.created(created);
        } catch (DataIntegrityViolationException ex) {
            Optional<IdempotentResult<TransactionResponse>> raced = findExistingInDb(userId, key, requestHash);
            if (raced.isPresent()) {
                return raced.get();
            }
            if (acquiredRedisLock) {
                deleteRedisKeyBestEffort(redisKey);
            }
            if (isReversalUniqueViolation(ex)) {
                throw new TransactionAlreadyReversedException("Transaction has already been reversed");
            }
            throw ex;
        } catch (RuntimeException ex) {
            if (acquiredRedisLock) {
                deleteRedisKeyBestEffort(redisKey);
            }
            throw ex;
        }
    }

    private Optional<IdempotentResult<TransactionResponse>> inspectExistingRedisState(
            String redisKey,
            UUID userId,
            String key,
            String requestHash
    ) {
        String value = redisTemplate.opsForValue().get(redisKey);
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split("\\|", 3);
        if (parts.length < 2) {
            log.warn("Malformed Redis idempotency value for key '{}'; ignoring", redisKey);
            return Optional.empty();
        }

        String status = parts[0];
        String storedHash = parts[1];
        if (!storedHash.equals(requestHash)) {
            throw new IdempotencyKeyReusedException(
                    "Idempotency-Key '" + key + "' was already used with a different request payload"
            );
        }

        if (STATUS_IN_PROGRESS.equals(status)) {
            // Guard against crash between DB commit and Redis COMPLETED update:
            // check PostgreSQL before returning 409 Conflict.
            Optional<IdempotentResult<TransactionResponse>> committed = findExistingInDb(userId, key, requestHash);
            if (committed.isPresent()) {
                return committed;
            }
            throw new IdempotencyConflictException(
                    "A request with Idempotency-Key '" + key + "' is currently in progress",
                    1L
            );
        }

        if (STATUS_COMPLETED.equals(status) && parts.length == 3) {
            UUID txId = UUID.fromString(parts[2]);
            TransactionResponse response = loadTransactionById(txId)
                    .or(() -> loadTransactionByUserAndKey(userId, key))
                    .orElse(null);
            if (response != null) {
                return Optional.of(IdempotentResult.replayed(response));
            }
        }
        return Optional.empty();
    }

    private Optional<IdempotentResult<TransactionResponse>> findExistingInDb(
            UUID userId,
            String key,
            String requestHash
    ) {
        return readOnlyTxTemplate.execute(status -> {
            Optional<Transaction> existingOpt = transactionRepository.findByInitiatedByAndIdempotencyKey(userId, key);
            if (existingOpt.isEmpty()) {
                return Optional.empty();
            }
            Transaction existing = existingOpt.get();
            if (!existing.getRequestHash().equals(requestHash)) {
                throw new IdempotencyKeyReusedException(
                        "Idempotency-Key '" + key + "' was already used with a different request payload"
                );
            }
            List<LedgerEntry> entries = ledgerEntryRepository.findByTransactionIdOrderByIdAsc(existing.getId());
            TransactionResponse response = transactionMapper.toResponse(existing, entries);
            cacheCompletedBestEffort(REDIS_KEY_PREFIX + userId + ":" + key, requestHash, existing.getId());
            return Optional.of(IdempotentResult.replayed(response));
        });
    }

    private Optional<TransactionResponse> loadTransactionById(UUID txId) {
        return readOnlyTxTemplate.execute(status -> transactionRepository.findById(txId)
                .map(tx -> transactionMapper.toResponse(
                        tx, ledgerEntryRepository.findByTransactionIdOrderByIdAsc(tx.getId())
                )));
    }

    private Optional<TransactionResponse> loadTransactionByUserAndKey(UUID userId, String key) {
        return readOnlyTxTemplate.execute(status -> transactionRepository.findByInitiatedByAndIdempotencyKey(userId, key)
                .map(tx -> transactionMapper.toResponse(
                        tx, ledgerEntryRepository.findByTransactionIdOrderByIdAsc(tx.getId())
                )));
    }

    private void cacheCompletedBestEffort(String redisKey, String requestHash, UUID txId) {
        try {
            redisTemplate.opsForValue().set(
                    redisKey,
                    STATUS_COMPLETED + "|" + requestHash + "|" + txId,
                    completedTtl
            );
        } catch (DataAccessException ex) {
            log.warn("Failed to update Redis idempotency cache for key '{}' after DB commit", redisKey, ex);
        }
    }

    private void deleteRedisKeyBestEffort(String redisKey) {
        try {
            redisTemplate.delete(redisKey);
        } catch (DataAccessException ex) {
            log.warn("Failed to release Redis idempotency key '{}' after operation failure", redisKey, ex);
        }
    }

    public static String validateKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new InvalidIdempotencyKeyException("Idempotency-Key header must not be blank");
        }
        String trimmed = rawKey.trim();
        if (!IDEMPOTENCY_KEY_PATTERN.matcher(trimmed).matches()) {
            throw new InvalidIdempotencyKeyException(
                    "Idempotency-Key must be 3-64 characters matching [A-Za-z0-9_-]"
            );
        }
        return trimmed;
    }

    private boolean isReversalUniqueViolation(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            String msg = current.getMessage();
            if (msg != null && msg.contains("uq_transactions_reversal_of")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
