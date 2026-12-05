package com.ledgerlock.service;

import com.ledgerlock.filter.RequestIdFilter;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReconciliationSchedulerAndFilterTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    @Mock
    private ReconciliationService reconciliationService;

    @Test
    void schedulerAcquiresRedisLockRunsReconciliationAndReleasesLock() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(eq("lock:reconciliation:scheduled"), anyString(), any(Duration.class)))
                .thenReturn(true);

        ReconciliationScheduler scheduler = new ReconciliationScheduler(redisTemplate, reconciliationService);
        scheduler.runScheduledReconciliation();

        verify(reconciliationService).runReconciliation("SCHEDULED_JOB");
        verify(redisTemplate).execute(any(RedisScript.class), eq(List.of("lock:reconciliation:scheduled")), anyString());
    }

    @Test
    void schedulerSkipsWhenLockAlreadyHeldOrRedisUnavailable() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(eq("lock:reconciliation:scheduled"), anyString(), any(Duration.class)))
                .thenReturn(false);

        ReconciliationScheduler scheduler = new ReconciliationScheduler(redisTemplate, reconciliationService);
        scheduler.runScheduledReconciliation();

        when(valueOps.setIfAbsent(eq("lock:reconciliation:scheduled"), anyString(), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("Redis down"));
        scheduler.runScheduledReconciliation();

        verify(reconciliationService, never()).runReconciliation(anyString());
    }

    @Test
    void requestIdFilterEchoesValidIdReplacesInvalidAndClearsMdc() throws Exception {
        RequestIdFilter filter = new RequestIdFilter();

        // Valid X-Request-ID preserved
        MockHttpServletRequest validReq = new MockHttpServletRequest("GET", "/api/v1/accounts");
        validReq.addHeader("X-Request-ID", "trace-abc-12345");
        MockHttpServletResponse validRes = new MockHttpServletResponse();
        FilterChain assertMdcChain = (req, res) -> assertThat(MDC.get("requestId")).isEqualTo("trace-abc-12345");

        filter.doFilter(validReq, validRes, assertMdcChain);
        assertThat(validRes.getHeader("X-Request-ID")).isEqualTo("trace-abc-12345");
        assertThat(MDC.get("requestId")).isNull();

        // Invalid X-Request-ID replaced with UUID
        MockHttpServletRequest invalidReq = new MockHttpServletRequest("GET", "/api/v1/accounts");
        invalidReq.addHeader("X-Request-ID", "bad!id");
        MockHttpServletResponse invalidRes = new MockHttpServletResponse();
        filter.doFilter(invalidReq, invalidRes, (req, res) ->
                assertThat(UUID.fromString(MDC.get("requestId"))).isNotNull()
        );
        assertThat(UUID.fromString(invalidRes.getHeader("X-Request-ID"))).isNotNull();
        assertThat(MDC.get("requestId")).isNull();

        // Missing X-Request-ID generates UUID
        MockHttpServletRequest missingReq = new MockHttpServletRequest("GET", "/api/v1/accounts");
        MockHttpServletResponse missingRes = new MockHttpServletResponse();
        filter.doFilter(missingReq, missingRes, (req, res) -> { });
        assertThat(UUID.fromString(missingRes.getHeader("X-Request-ID"))).isNotNull();
    }
}
