package com.ledgerlock.config;

import com.ledgerlock.validation.PasswordPolicyValidator;
import jakarta.annotation.PostConstruct;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * Enforces strict fail-fast security invariants when running under the {@code prod} profile.
 */
@Component
public class ProdSecurityValidator {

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
        if (!environment.acceptsProfiles(Profiles.of("prod"))) {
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
