package com.ledgerlock.service;

import com.ledgerlock.config.IdempotencyProperties;
import com.ledgerlock.domain.entity.LedgerEntry;
import com.ledgerlock.domain.entity.Transaction;
import com.ledgerlock.domain.enums.EntryDirection;
import com.ledgerlock.domain.enums.TransactionStatus;
import com.ledgerlock.domain.enums.TransactionType;
import com.ledgerlock.dto.response.TransactionResponse;
import com.ledgerlock.exception.GlobalExceptionHandler;
import com.ledgerlock.exception.IdempotencyConflictException;
import com.ledgerlock.exception.IdempotencyKeyReusedException;
import com.ledgerlock.exception.InsufficientFundsException;
import com.ledgerlock.exception.TransactionAlreadyReversedException;
import com.ledgerlock.mapper.TransactionMapper;
import com.ledgerlock.metrics.LedgerMetrics;
import com.ledgerlock.repository.LedgerEntryRepository;
import com.ledgerlock.repository.TransactionRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private LedgerEntryRepository ledgerEntryRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private IdempotencyService idempotencyService;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        idempotencyService = new IdempotencyService(
                redisTemplate,
                transactionRepository,
                ledgerEntryRepository,
                new TransactionMapper(),
                transactionManager,
                new IdempotencyProperties(24),
                new LedgerMetrics(new SimpleMeterRegistry())
        );
    }

    @Test
    void throwsConflictWithRetryAfterWhenKeyIsInProgressWithSameHash() {
        UUID userId = UUID.randomUUID();
        String redisKey = "idem:" + userId + ":key-1";
        when(valueOps.setIfAbsent(eq(redisKey), eq("IN_PROGRESS|hash-1"), eq(Duration.ofSeconds(60)))).thenReturn(false);
        when(valueOps.get(redisKey)).thenReturn("IN_PROGRESS|hash-1");
        when(transactionRepository.findByInitiatedByAndIdempotencyKey(userId, "key-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> idempotencyService.execute(userId, "key-1", "hash-1", () -> {
            throw new AssertionError("Should not invoke operation");
        }))
                .isInstanceOf(IdempotencyConflictException.class)
                .satisfies(ex -> assertThat(((IdempotencyConflictException) ex).getRetryAfterSeconds()).isPositive());
    }

    @Test
    void replaysFromDbAndRepairsRedisWhenInProgressAfterCommit() {
        UUID userId = UUID.randomUUID();
        UUID txId = UUID.randomUUID();
        String redisKey = "idem:" + userId + ":key-crash";
        when(valueOps.setIfAbsent(eq(redisKey), eq("IN_PROGRESS|hash-1"), eq(Duration.ofSeconds(60)))).thenReturn(false);
        when(valueOps.get(redisKey)).thenReturn("IN_PROGRESS|hash-1");

        Transaction committedTx = new Transaction(
                txId, userId, "key-crash", "hash-1",
                TransactionType.DEPOSIT, TransactionStatus.POSTED,
                "Deposit", "REF", null, "req-1"
        );
        LedgerEntry e1 = LedgerEntry.of(txId, UUID.randomUUID(), EntryDirection.DEBIT,
                new BigDecimal("50.00"), new BigDecimal("-50.00"));
        LedgerEntry e2 = LedgerEntry.of(txId, UUID.randomUUID(), EntryDirection.CREDIT,
                new BigDecimal("50.00"), new BigDecimal("50.00"));

        when(transactionRepository.findByInitiatedByAndIdempotencyKey(userId, "key-crash"))
                .thenReturn(Optional.of(committedTx));
        when(ledgerEntryRepository.findByTransactionIdOrderByIdAsc(txId)).thenReturn(List.of(e1, e2));

        IdempotentResult<TransactionResponse> result = idempotencyService.execute(userId, "key-crash", "hash-1", () -> {
            throw new AssertionError("Should replay committed transaction instead of re-executing");
        });

        assertThat(result.replayed()).isTrue();
        assertThat(result.body().id()).isEqualTo(txId);
        verify(valueOps).set(eq(redisKey), eq("COMPLETED|hash-1|" + txId), eq(Duration.ofHours(24)));
    }

    @Test
    void throwsKeyReusedWhenHashDiffers() {
        UUID userId = UUID.randomUUID();
        String redisKey = "idem:" + userId + ":key-1";
        when(valueOps.setIfAbsent(eq(redisKey), eq("IN_PROGRESS|hash-new"), any(Duration.class))).thenReturn(false);
        when(valueOps.get(redisKey)).thenReturn("COMPLETED|hash-old|" + UUID.randomUUID());

        assertThatThrownBy(() -> idempotencyService.execute(userId, "key-1", "hash-new", () -> {
            throw new AssertionError("Should not invoke operation");
        }))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }

    @Test
    void deletesRedisKeyOnOperationFailureSoRetryIsAllowed() {
        UUID userId = UUID.randomUUID();
        String redisKey = "idem:" + userId + ":key-fail";
        when(valueOps.setIfAbsent(eq(redisKey), eq("IN_PROGRESS|hash-1"), any(Duration.class))).thenReturn(true);

        assertThatThrownBy(() -> idempotencyService.execute(userId, "key-fail", "hash-1", () -> {
            throw new InsufficientFundsException("Not enough money");
        })).isInstanceOf(InsufficientFundsException.class);

        verify(redisTemplate).delete(redisKey);
    }

    @Test
    void fallsBackToDatabaseWhenRedisIsUnavailableAndReplaysOnUniqueConstraintRace() {
        UUID userId = UUID.randomUUID();
        UUID txId = UUID.randomUUID();
        String redisKey = "idem:" + userId + ":key-outage";

        when(valueOps.setIfAbsent(eq(redisKey), eq("IN_PROGRESS|hash-1"), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("Redis down"));

        Transaction existingTx = new Transaction(
                txId, userId, "key-outage", "hash-1",
                TransactionType.DEPOSIT, TransactionStatus.POSTED,
                "Deposit", "REF", null, "req-1"
        );
        LedgerEntry e1 = LedgerEntry.of(txId, UUID.randomUUID(), EntryDirection.DEBIT,
                new BigDecimal("50.00"), new BigDecimal("-50.00"));
        LedgerEntry e2 = LedgerEntry.of(txId, UUID.randomUUID(), EntryDirection.CREDIT,
                new BigDecimal("50.00"), new BigDecimal("50.00"));

        // First pre-check misses; concurrent commit triggers DataIntegrityViolationException; fallback finds row
        AtomicBoolean firstLookup = new AtomicBoolean(true);
        when(transactionRepository.findByInitiatedByAndIdempotencyKey(userId, "key-outage"))
                .thenAnswer(inv -> firstLookup.getAndSet(false) ? Optional.empty() : Optional.of(existingTx));
        when(ledgerEntryRepository.findByTransactionIdOrderByIdAsc(txId)).thenReturn(List.of(e1, e2));

        IdempotentResult<TransactionResponse> result = idempotencyService.execute(
                userId,
                "key-outage",
                "hash-1",
                () -> {
                    throw new DataIntegrityViolationException("duplicate key value violates unique constraint");
                }
        );

        assertThat(result.replayed()).isTrue();
        assertThat(result.body().id()).isEqualTo(txId);
    }

    @Test
    void releasesRedisLockWhenNonIdempotencyDataIntegrityViolationOccurs() {
        UUID userId = UUID.randomUUID();
        String redisKey = "idem:" + userId + ":key-div";
        when(valueOps.setIfAbsent(eq(redisKey), eq("IN_PROGRESS|hash-1"), any(Duration.class))).thenReturn(true);
        when(transactionRepository.findByInitiatedByAndIdempotencyKey(userId, "key-div")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> idempotencyService.execute(userId, "key-div", "hash-1", () -> {
            throw new DataIntegrityViolationException("chk_accounts_no_negative_balance");
        })).isInstanceOf(DataIntegrityViolationException.class);

        verify(redisTemplate).delete(redisKey);
    }

    @Test
    void releasesRedisLockAndMapsReversalUniqueConstraintViolation() {
        UUID userId = UUID.randomUUID();
        String redisKey = "idem:" + userId + ":key-rev-dup";
        when(valueOps.setIfAbsent(eq(redisKey), eq("IN_PROGRESS|hash-1"), any(Duration.class))).thenReturn(true);
        when(transactionRepository.findByInitiatedByAndIdempotencyKey(userId, "key-rev-dup")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> idempotencyService.execute(userId, "key-rev-dup", "hash-1", () -> {
            throw new DataIntegrityViolationException(
                    "constraint",
                    new RuntimeException("ERROR: duplicate key value violates unique constraint \"uq_transactions_reversal_of\"")
            );
        })).isInstanceOf(TransactionAlreadyReversedException.class);

        verify(redisTemplate).delete(redisKey);
    }

    @Test
    void doesNotDeleteRedisKeyOnFailureWhenRedisOutageFallbackRan() {
        UUID userId = UUID.randomUUID();
        String redisKey = "idem:" + userId + ":key-outage-fail";
        when(valueOps.setIfAbsent(eq(redisKey), eq("IN_PROGRESS|hash-1"), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("Redis down"));
        when(transactionRepository.findByInitiatedByAndIdempotencyKey(userId, "key-outage-fail"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> idempotencyService.execute(userId, "key-outage-fail", "hash-1", () -> {
            throw new InsufficientFundsException("Insufficient funds");
        })).isInstanceOf(InsufficientFundsException.class);

        verify(redisTemplate, never()).delete(redisKey);
    }

    @Test
    void globalExceptionHandlerMapsOptimisticLockAndUnexpectedErrorsWithCodeAndRequestId() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/transfers");

        ProblemDetail optLock = handler.handleOptimisticLock(
                new ObjectOptimisticLockingFailureException("Account", UUID.randomUUID()), request
        );
        assertThat(optLock.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(optLock.getProperties()).containsEntry("code", "OPTIMISTIC_LOCK_CONFLICT");
        assertThat(optLock.getProperties()).containsKey("requestId");

        ProblemDetail internal = handler.handleUnexpected(
                new RuntimeException("SELECT secret FROM internal_table failed"), request
        );
        assertThat(internal.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(internal.getProperties()).containsEntry("code", "INTERNAL_ERROR");
        assertThat(internal.getProperties()).containsKey("requestId");
        assertThat(internal.getDetail()).doesNotContain("SELECT secret");
    }
}
