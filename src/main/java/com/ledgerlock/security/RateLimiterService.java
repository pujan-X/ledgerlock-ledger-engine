package com.ledgerlock.security;

import com.ledgerlock.config.RateLimitProperties;
import com.ledgerlock.exception.RateLimitExceededException;
import com.ledgerlock.util.LogMasker;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.redis.lettuce.cas.LettuceBasedProxyManager;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Distributed rate limiter backed by Bucket4j + Redis (Lettuce), with automatic fail-safe fallback
 * to bounded local in-memory Bucket4j buckets if Redis is unreachable.
 */
@Service
public class RateLimiterService {

    private static final Logger log = LoggerFactory.getLogger(RateLimiterService.class);
    private static final int MAX_LOCAL_BUCKETS = 10_000;

    private final RateLimitProperties properties;
    private final String redisHost;
    private final int redisPort;
    private final String redisPassword;

    private final ConcurrentHashMap<String, Bucket> localBuckets = new ConcurrentHashMap<>();
    private final Object redisInitLock = new Object();
    private volatile RedisClient redisClient;
    private volatile StatefulRedisConnection<String, byte[]> redisConnection;
    private volatile LettuceBasedProxyManager<String> proxyManager;

    public RateLimiterService(
            RateLimitProperties properties,
            @Value("${spring.data.redis.host:localhost}") String redisHost,
            @Value("${spring.data.redis.port:6379}") int redisPort,
            @Value("${spring.data.redis.password:}") String redisPassword
    ) {
        this.properties = properties;
        this.redisHost = redisHost;
        this.redisPort = redisPort;
        this.redisPassword = redisPassword;
    }

    public void checkApiIpLimit(String ipAddress) {
        consumeOrThrow("rl:api:ip:" + normalizeIp(ipAddress), properties.apiPerIpPerMinute(), "API rate limit exceeded");
    }

    public void checkLoginIpLimit(String ipAddress) {
        consumeOrThrow("rl:login:ip:" + normalizeIp(ipAddress), properties.loginPerIpPerMinute(),
                "Too many login attempts from this IP address");
    }

    public void checkLoginEmailLimit(String normalizedEmail) {
        consumeOrThrow("rl:login:email:" + normalizedEmail, properties.loginPerEmailPerMinute(),
                "Too many login attempts for this account");
    }

    public void checkMoneyMovementUserLimit(UUID userId) {
        consumeOrThrow("rl:tx:user:" + userId, properties.moneyMovementPerUserPerMinute(),
                "Money movement rate limit exceeded");
    }

    void consumeOrThrow(String bucketKey, long capacityPerMinute, String message) {
        ConsumptionProbe probe = tryConsume(bucketKey, capacityPerMinute);
        if (!probe.isConsumed()) {
            long waitSeconds = Math.max(1L, TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()) + 1L);
            throw new RateLimitExceededException(message, waitSeconds);
        }
    }

    private ConsumptionProbe tryConsume(String bucketKey, long capacityPerMinute) {
        BucketConfiguration config = buildConfig(capacityPerMinute);
        try {
            LettuceBasedProxyManager<String> manager = getOrInitProxyManager();
            if (manager != null) {
                return manager.builder()
                        .build(bucketKey, () -> config)
                        .tryConsumeAndReturnRemaining(1);
            }
        } catch (RuntimeException ex) {
            log.warn("Redis rate limiter unavailable for bucket '{}'; falling back to local in-memory limiter",
                    sanitizeBucketKeyForLog(bucketKey), ex);
        }
        return consumeLocal(bucketKey, capacityPerMinute);
    }

    private ConsumptionProbe consumeLocal(String bucketKey, long capacityPerMinute) {
        if (localBuckets.size() >= MAX_LOCAL_BUCKETS && !localBuckets.containsKey(bucketKey)) {
            localBuckets.clear();
        }
        Bucket bucket = localBuckets.computeIfAbsent(bucketKey, k -> Bucket.builder()
                .addLimit(minuteBandwidth(capacityPerMinute))
                .build());
        return bucket.tryConsumeAndReturnRemaining(1);
    }

    private BucketConfiguration buildConfig(long capacityPerMinute) {
        return BucketConfiguration.builder()
                .addLimit(minuteBandwidth(capacityPerMinute))
                .build();
    }

    private Bandwidth minuteBandwidth(long capacityPerMinute) {
        return Bandwidth.builder()
                .capacity(capacityPerMinute)
                .refillIntervally(capacityPerMinute, Duration.ofMinutes(1))
                .build();
    }

    private LettuceBasedProxyManager<String> getOrInitProxyManager() {
        LettuceBasedProxyManager<String> current = this.proxyManager;
        if (current != null && redisConnection != null && redisConnection.isOpen()) {
            return current;
        }
        synchronized (redisInitLock) {
            if (this.proxyManager != null && redisConnection != null && redisConnection.isOpen()) {
                return this.proxyManager;
            }
            closeQuietly();
            RedisURI.Builder uriBuilder = RedisURI.builder()
                    .withHost(redisHost)
                    .withPort(redisPort)
                    .withTimeout(Duration.ofMillis(400));
            if (redisPassword != null && !redisPassword.isBlank()) {
                uriBuilder.withPassword(redisPassword.toCharArray());
            }
            this.redisClient = RedisClient.create(uriBuilder.build());
            this.redisConnection = this.redisClient.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE));
            this.proxyManager = LettuceBasedProxyManager.builderFor(this.redisConnection)
                    .withExpirationStrategy(
                            ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(Duration.ofMinutes(5))
                    )
                    .build();
            return this.proxyManager;
        }
    }

    @PreDestroy
    public void shutdown() {
        synchronized (redisInitLock) {
            closeQuietly();
        }
    }

    private void closeQuietly() {
        try {
            if (redisConnection != null) {
                redisConnection.close();
            }
        } catch (RuntimeException ignored) {
        }
        try {
            if (redisClient != null) {
                redisClient.shutdown();
            }
        } catch (RuntimeException ignored) {
        }
        this.redisConnection = null;
        this.redisClient = null;
        this.proxyManager = null;
    }

    private String normalizeIp(String ip) {
        return (ip == null || ip.isBlank()) ? "unknown" : ip.trim();
    }

    private String sanitizeBucketKeyForLog(String bucketKey) {
        if (bucketKey.startsWith("rl:login:email:")) {
            return "rl:login:email:" + LogMasker.maskEmail(bucketKey.substring("rl:login:email:".length()));
        }
        return bucketKey;
    }
}
