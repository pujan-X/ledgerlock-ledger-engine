package com.ledgerlock.config;

import com.ledgerlock.validation.PasswordPolicyValidator;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Enforces fail-fast security invariants on startup: prevents accidental activation of the
 * {@code loadtest} profile alongside {@code prod} and rejects weak or placeholder secrets
 * ({@code JWT_SECRET}, {@code ADMIN_PASSWORD}) in {@code prod}.
 */
@Component
public class ProdSecurityValidator {

    public static final String ENV_EXAMPLE_JWT_PLACEHOLDER =
            "replace-with-at-least-32-byte-random-secret-key";

    private static final Logger log = LoggerFactory.getLogger(ProdSecurityValidator.class);

    private final Environment environment;
    private final AdminSeedProperties adminSeedProperties;
    private final JwtProperties jwtProperties;
    private final PasswordPolicyValidator passwordPolicyValidator;

    public ProdSecurityValidator(
            Environment environment,
            AdminSeedProperties adminSeedProperties,
            JwtProperties jwtProperties,
            PasswordPolicyValidator passwordPolicyValidator
    ) {
        this.environment = environment;
        this.adminSeedProperties = adminSeedProperties;
        this.jwtProperties = jwtProperties;
        this.passwordPolicyValidator = passwordPolicyValidator;
    }

    @PostConstruct
    public void validateProdConfiguration() {
        boolean isProd = environment.acceptsProfiles(Profiles.of("prod"));
        boolean isLoadTest = environment.acceptsProfiles(Profiles.of("loadtest"));

        if (isProd && isLoadTest) {
            throw new IllegalStateException(
                    "SECURITY VIOLATION: 'loadtest' profile must never be active together with 'prod'"
            );
        }
        if (isLoadTest) {
            log.warn("PROFILE 'loadtest' ACTIVE: rate limits and lockout thresholds are raised for load testing only");
        }
        if (!isProd) {
            return;
        }

        String jwtSecret = jwtProperties == null ? null : jwtProperties.secret();
        if (jwtSecret == null || jwtSecret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET must be set in 'prod' profile");
        }
        String trimmedJwt = jwtSecret.trim();
        if (trimmedJwt.equalsIgnoreCase(ENV_EXAMPLE_JWT_PLACEHOLDER)
                || trimmedJwt.toLowerCase(Locale.ROOT).contains("replace-with")
                || trimmedJwt.toLowerCase(Locale.ROOT).contains("change-me")) {
            throw new IllegalStateException(
                    "Placeholder JWT_SECRET from .env.example detected under 'prod' profile; configure a unique random secret"
            );
        }
        if (trimmedJwt.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 bytes (256 bits) in 'prod' profile");
        }

        String adminPassword = adminSeedProperties.password();
        if (adminPassword != null && !adminPassword.isBlank()
                && passwordPolicyValidator.isWeakAdminSecret(adminPassword)) {
            throw new IllegalStateException(
                    "Weak ADMIN_PASSWORD detected under 'prod' profile; minimum 12 non-common characters required"
            );
        }
    }
}
