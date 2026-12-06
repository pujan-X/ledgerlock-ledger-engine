package com.ledgerlock.config;

import com.ledgerlock.validation.PasswordPolicyValidator;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * Enforces fail-fast security invariants on startup: prevents accidental activation of the
 * {@code loadtest} profile alongside {@code prod} and rejects weak admin credentials in {@code prod}.
 */
@Component
public class ProdSecurityValidator {

    private static final Logger log = LoggerFactory.getLogger(ProdSecurityValidator.class);

    private final Environment environment;
    private final AdminSeedProperties adminSeedProperties;
    private final PasswordPolicyValidator passwordPolicyValidator;

    public ProdSecurityValidator(
            Environment environment,
            AdminSeedProperties adminSeedProperties,
            PasswordPolicyValidator passwordPolicyValidator
    ) {
        this.environment = environment;
        this.adminSeedProperties = adminSeedProperties;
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
        String adminPassword = adminSeedProperties.password();
        if (adminPassword != null && !adminPassword.isBlank()
                && passwordPolicyValidator.isWeakAdminSecret(adminPassword)) {
            throw new IllegalStateException(
                    "Weak ADMIN_PASSWORD detected under 'prod' profile; minimum 12 non-common characters required"
            );
        }
    }
}
