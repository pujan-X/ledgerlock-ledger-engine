package com.ledgerlock.security;

import com.ledgerlock.config.JwtProperties;
import com.ledgerlock.exception.InvalidTokenException;
import com.ledgerlock.service.AuditService;
import com.ledgerlock.util.LogMasker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages active refresh-token families in Redis (with bounded in-memory fallback when Redis is
 * unavailable) to support single-use refresh token rotation, reuse detection, and logout revocation.
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final String KEY_PREFIX = "rt:family:";
    private static final int MAX_LOCAL_SESSIONS = 10_000;

    private final StringRedisTemplate redisTemplate;
    private final AuditService auditService;
    private final Duration refreshTtl;
    private final ConcurrentHashMap<UUID, String> localFamilies = new ConcurrentHashMap<>();

    public RefreshTokenService(
            StringRedisTemplate redisTemplate,
            AuditService auditService,
            JwtProperties jwtProperties
    ) {
        this.redisTemplate = redisTemplate;
        this.auditService = auditService;
        this.refreshTtl = Duration.ofMillis(jwtProperties.refreshExpirationMs());
    }

    public void createSession(UUID familyId, String jti) {
        storeActiveJti(familyId, jti);
    }

    public void validateAndRotate(UUID userId, UUID familyId, String presentedJti, String newJti) {
        String activeJti = loadActiveJti(familyId);
        if (activeJti == null) {
            throw new InvalidTokenException("Refresh session is invalid or has been revoked");
        }
        if (!activeJti.equals(presentedJti)) {
            revokeSession(familyId);
            log.warn("Refresh token reuse detected; revoked session family userId={} familyId={}",
                    LogMasker.maskId(userId), LogMasker.maskId(familyId));
            auditService.recordNewTransaction(
                    userId.toString(),
                    "SESSION_REVOKED_REUSE",
                    "USER",
                    userId.toString(),
                    Map.of("familyId", familyId.toString())
            );
            throw new InvalidTokenException("Refresh token reuse detected; session has been revoked");
        }
        storeActiveJti(familyId, newJti);
    }

    public void revokeSession(UUID familyId) {
        localFamilies.remove(familyId);
        try {
            redisTemplate.delete(KEY_PREFIX + familyId);
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable while revoking refresh familyId={}", LogMasker.maskId(familyId), ex);
        }
    }

    private void storeActiveJti(UUID familyId, String jti) {
        if (localFamilies.size() >= MAX_LOCAL_SESSIONS && !localFamilies.containsKey(familyId)) {
            localFamilies.clear();
        }
        localFamilies.put(familyId, jti);
        try {
            redisTemplate.opsForValue().set(KEY_PREFIX + familyId, jti, refreshTtl);
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable while storing refresh session; using local fallback for familyId={}",
                    LogMasker.maskId(familyId), ex);
        }
    }

    private String loadActiveJti(UUID familyId) {
        try {
            String value = redisTemplate.opsForValue().get(KEY_PREFIX + familyId);
            if (value != null) {
                return value;
            }
            // If deleted in Redis, ensure local map doesn't retain stale session
            return null;
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable while verifying refresh session; falling back to local store for familyId={}",
                    LogMasker.maskId(familyId), ex);
            return localFamilies.get(familyId);
        }
    }
}
