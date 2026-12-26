package com.ledgerlock.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerlock.config.JwtProperties;
import com.ledgerlock.domain.entity.Role;
import com.ledgerlock.domain.entity.User;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.exception.InvalidTokenException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class JwtTokenProvider {

    private static final int MIN_SECRET_BYTES = 32; // 256 bits
    private static final int MAX_HEADER_SEGMENT_LENGTH = 1024;
    private static final ObjectMapper HEADER_MAPPER = new ObjectMapper();
    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_ROLES = "roles";
    private static final String CLAIM_TOKEN_TYPE = "token_type";
    private static final String CLAIM_FAMILY_ID = "fid";
    private static final String TOKEN_TYPE_ACCESS = "ACCESS";
    private static final String TOKEN_TYPE_REFRESH = "REFRESH";

    private final SecretKey signingKey;
    private final long accessExpirationMs;
    private final long refreshExpirationMs;

    public JwtTokenProvider(JwtProperties properties) {
        if (properties.secret() == null || properties.secret().isBlank()) {
            throw new IllegalStateException("JWT secret must be configured via JWT_SECRET environment variable");
        }
        byte[] keyBytes = properties.secret().getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "JWT secret must be at least 256 bits (32 bytes), got " + (keyBytes.length * 8) + " bits"
            );
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.accessExpirationMs = properties.accessExpirationMs();
        this.refreshExpirationMs = properties.refreshExpirationMs();
    }

    public String generateAccessToken(User user) {
        Instant now = Instant.now();
        List<String> roles = user.getRoles().stream()
                .map(Role::getName)
                .map(Enum::name)
                .sorted()
                .toList();

        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(user.getId().toString())
                .claim(CLAIM_EMAIL, user.getEmail())
                .claim(CLAIM_ROLES, roles)
                .claim(CLAIM_TOKEN_TYPE, TOKEN_TYPE_ACCESS)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(accessExpirationMs)))
                .signWith(signingKey)
                .compact();
    }

    public String generateRefreshToken(User user) {
        return generateRefreshToken(user, UUID.randomUUID(), UUID.randomUUID().toString());
    }

    public String generateRefreshToken(User user, UUID familyId, String jti) {
        Instant now = Instant.now();
        return Jwts.builder()
                .id(jti)
                .subject(user.getId().toString())
                .claim(CLAIM_FAMILY_ID, familyId.toString())
                .claim(CLAIM_TOKEN_TYPE, TOKEN_TYPE_REFRESH)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(refreshExpirationMs)))
                .signWith(signingKey)
                .compact();
    }

    public LedgerUserPrincipal parseAccessToken(String token) {
        Claims claims = parseSignedClaims(token);
        String tokenType = claims.get(CLAIM_TOKEN_TYPE, String.class);
        if (!TOKEN_TYPE_ACCESS.equals(tokenType)) {
            throw new InvalidTokenException("Token is not an access token");
        }
        UUID userId = parseUuid(claims.getSubject(), "Invalid JWT subject");
        String email = claims.get(CLAIM_EMAIL, String.class);
        List<?> rawRoles = claims.get(CLAIM_ROLES, List.class);
        if (email == null || rawRoles == null || rawRoles.isEmpty()) {
            throw new InvalidTokenException("Access token is missing required claims");
        }
        Set<UserRole> roles = rawRoles.stream()
                .map(Object::toString)
                .map(UserRole::valueOf)
                .collect(Collectors.toUnmodifiableSet());

        return new LedgerUserPrincipal(userId, email, "", true, roles);
    }

    public UUID parseRefreshTokenUserId(String token) {
        return parseRefreshToken(token).userId();
    }

    public RefreshTokenClaims parseRefreshToken(String token) {
        Claims claims = parseSignedClaims(token);
        String tokenType = claims.get(CLAIM_TOKEN_TYPE, String.class);
        if (!TOKEN_TYPE_REFRESH.equals(tokenType)) {
            throw new InvalidTokenException("Token is not a refresh token");
        }
        UUID userId = parseUuid(claims.getSubject(), "Invalid JWT subject");
        UUID familyId = parseUuid(claims.get(CLAIM_FAMILY_ID, String.class), "Missing refresh token family id");
        String jti = claims.getId();
        if (jti == null || jti.isBlank()) {
            throw new InvalidTokenException("Missing refresh token id");
        }
        return new RefreshTokenClaims(userId, familyId, jti);
    }

    public long getAccessExpirationSeconds() {
        return accessExpirationMs / 1000L;
    }

    private Claims parseSignedClaims(String token) {
        assertSignedJwsWithoutCompression(token);
        try {
            return Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (JwtException | IllegalArgumentException ex) {
            throw new InvalidTokenException("Invalid or expired JWT token");
        }
    }

    /**
     * Rejects non-compact, JWE (5-segment), and compressed ("zip") tokens before invoking JJWT so
     * encrypted payloads and JWE decompression paths (CVE-2026-142242) are never reached.
     */
    private void assertSignedJwsWithoutCompression(String token) {
        if (token == null || token.isBlank()) {
            throw new InvalidTokenException("Invalid or expired JWT token");
        }
        int firstDot = token.indexOf('.');
        if (firstDot <= 0 || firstDot > MAX_HEADER_SEGMENT_LENGTH) {
            throw new InvalidTokenException("Invalid or expired JWT token");
        }
        int secondDot = token.indexOf('.', firstDot + 1);
        if (secondDot <= firstDot + 1) {
            throw new InvalidTokenException("Invalid or expired JWT token");
        }
        if (token.indexOf('.', secondDot + 1) != -1) {
            throw new InvalidTokenException("Invalid or expired JWT token");
        }

        byte[] headerBytes;
        try {
            headerBytes = Base64.getUrlDecoder().decode(token.substring(0, firstDot));
            JsonNode header = HEADER_MAPPER.readTree(headerBytes);
            if (header == null || !header.isObject()) {
                throw new InvalidTokenException("Invalid or expired JWT token");
            }
            if (header.has("zip") || header.has("enc")) {
                throw new InvalidTokenException("Invalid or expired JWT token");
            }
        } catch (IllegalArgumentException | IOException ex) {
            throw new InvalidTokenException("Invalid or expired JWT token");
        }
    }

    private UUID parseUuid(String raw, String errorMessage) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new InvalidTokenException(errorMessage);
        }
    }

    public record RefreshTokenClaims(UUID userId, UUID familyId, String jti) {
    }
}
