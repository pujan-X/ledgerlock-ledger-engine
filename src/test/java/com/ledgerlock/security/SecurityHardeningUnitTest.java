package com.ledgerlock.security;

import com.ledgerlock.config.AdminSeedProperties;
import com.ledgerlock.config.CorsProperties;
import com.ledgerlock.config.JwtProperties;
import com.ledgerlock.config.ProdSecurityValidator;
import com.ledgerlock.config.RateLimitProperties;
import com.ledgerlock.exception.RateLimitExceededException;
import com.ledgerlock.exception.WeakPasswordException;
import com.ledgerlock.util.LogMasker;
import com.ledgerlock.util.PaginationUtils;
import com.ledgerlock.validation.PasswordPolicyValidator;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityHardeningUnitTest {

    @Test
    void corsPropertiesRejectsWildcardOriginAtStartup() {
        assertThatThrownBy(() -> new CorsProperties(List.of("*")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Wildcard");

        assertThatThrownBy(() -> new CorsProperties(List.of("https://*.ledgerlock.dev")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Wildcard");

        CorsProperties valid = new CorsProperties(List.of("https://app.ledgerlock.dev"));
        assertThat(valid.allowedOrigins()).containsExactly("https://app.ledgerlock.dev");
    }

    @Test
    void passwordPolicyRejectsShortCommonAndEmailContainingPasswords() {
        PasswordPolicyValidator validator = new PasswordPolicyValidator();

        assertThatThrownBy(() -> validator.validate("Short123!", "alice@ledgerlock.dev"))
                .isInstanceOf(WeakPasswordException.class)
                .hasMessageContaining("12");

        assertThatThrownBy(() -> validator.validate("password1234", "alice@ledgerlock.dev"))
                .isInstanceOf(WeakPasswordException.class)
                .hasMessageContaining("common");

        assertThatThrownBy(() -> validator.validate("MyAliceSecret99!", "alice@ledgerlock.dev"))
                .isInstanceOf(WeakPasswordException.class)
                .hasMessageContaining("email");

        validator.validate("Correct-Horse-Battery-99!", "alice@ledgerlock.dev");
    }

    @Test
    void paginationUtilsCapsPageSizeAndRejectsDisallowedSortFields() {
        Pageable oversized = PageRequest.of(0, 500, Sort.by(Sort.Order.asc("createdAt")));
        Pageable sanitized = PaginationUtils.sanitize(
                oversized,
                Set.of("createdAt", "name"),
                Sort.by(Sort.Order.desc("createdAt"))
        );
        assertThat(sanitized.getPageSize()).isEqualTo(100);

        Pageable maliciousSort = PageRequest.of(0, 20, Sort.by(Sort.Order.asc("passwordHash")));
        assertThatThrownBy(() -> PaginationUtils.sanitize(
                maliciousSort,
                Set.of("createdAt", "name"),
                Sort.by(Sort.Order.desc("createdAt"))
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported sort property");
    }

    @Test
    void prodSecurityValidatorRejectsWeakAdminPasswordAndPlaceholderJwtSecretInProdProfile() {
        MockEnvironment prodEnv = new MockEnvironment().withProperty("spring.profiles.active", "prod");
        prodEnv.setActiveProfiles("prod");
        PasswordPolicyValidator policy = new PasswordPolicyValidator();
        JwtProperties strongJwt = new JwtProperties(
                "random-production-signing-secret-with-more-than-32-bytes-key", 900_000L, 604_800_000L
        );

        ProdSecurityValidator placeholderJwtValidator = new ProdSecurityValidator(
                prodEnv,
                new AdminSeedProperties("admin@ledgerlock.dev", "UltraStrongAdminPass#99", "Admin"),
                new JwtProperties(ProdSecurityValidator.ENV_EXAMPLE_JWT_PLACEHOLDER, 900_000L, 604_800_000L),
                policy
        );
        assertThatThrownBy(placeholderJwtValidator::validateProdConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Placeholder JWT_SECRET");

        ProdSecurityValidator shortJwtValidator = new ProdSecurityValidator(
                prodEnv,
                new AdminSeedProperties("admin@ledgerlock.dev", "UltraStrongAdminPass#99", "Admin"),
                new JwtProperties("too-short-secret", 900_000L, 604_800_000L),
                policy
        );
        assertThatThrownBy(shortJwtValidator::validateProdConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");

        ProdSecurityValidator weakValidator = new ProdSecurityValidator(
                prodEnv,
                new AdminSeedProperties("admin@ledgerlock.dev", "password1234", "Admin"),
                strongJwt,
                policy
        );
        assertThatThrownBy(weakValidator::validateProdConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Weak ADMIN_PASSWORD");

        ProdSecurityValidator strongValidator = new ProdSecurityValidator(
                prodEnv,
                new AdminSeedProperties("admin@ledgerlock.dev", "UltraStrongAdminPass#99", "Admin"),
                strongJwt,
                policy
        );
        strongValidator.validateProdConfiguration();

        MockEnvironment prodAndLoadtestEnv = new MockEnvironment();
        prodAndLoadtestEnv.setActiveProfiles("prod", "loadtest");
        ProdSecurityValidator conflictingValidator = new ProdSecurityValidator(
                prodAndLoadtestEnv,
                new AdminSeedProperties("admin@ledgerlock.dev", "UltraStrongAdminPass#99", "Admin"),
                strongJwt,
                policy
        );
        assertThatThrownBy(conflictingValidator::validateProdConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("loadtest");

        MockEnvironment loadtestOnlyEnv = new MockEnvironment();
        loadtestOnlyEnv.setActiveProfiles("loadtest");
        new ProdSecurityValidator(
                loadtestOnlyEnv,
                new AdminSeedProperties("admin@ledgerlock.dev", "UltraStrongAdminPass#99", "Admin"),
                new JwtProperties(ProdSecurityValidator.ENV_EXAMPLE_JWT_PLACEHOLDER, 900_000L, 604_800_000L),
                policy
        ).validateProdConfiguration();
    }

    @Test
    void rateLimiterFallsBackToInMemoryBucketAndStillLimitsWhenRedisIsUnreachable() {
        // Point to an unused local port so Redis is unreachable
        RateLimitProperties props = new RateLimitProperties(3, 3, 30, 120, 5, 15);
        RateLimiterService limiter = new RateLimiterService(props, "127.0.0.1", 19999, "");
        try {
            limiter.checkLoginIpLimit("10.0.0.42");
            limiter.checkLoginIpLimit("10.0.0.42");
            limiter.checkLoginIpLimit("10.0.0.42");

            assertThatThrownBy(() -> limiter.checkLoginIpLimit("10.0.0.42"))
                    .isInstanceOf(RateLimitExceededException.class)
                    .satisfies(ex -> assertThat(((RateLimitExceededException) ex).getRetryAfterSeconds()).isPositive());
        } finally {
            limiter.shutdown();
        }
    }

    @Test
    void logMaskerMasksEmailsAndUuids() {
        assertThat(LogMasker.maskEmail("alice@ledgerlock.dev")).isEqualTo("a***@ledgerlock.dev");
        UUID id = UUID.fromString("12345678-90ab-cdef-1234-567890abcdef");
        assertThat(LogMasker.maskId(id)).isEqualTo("1234****-****-****-********cdef");
    }
}
