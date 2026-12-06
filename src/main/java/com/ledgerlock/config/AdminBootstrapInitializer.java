package com.ledgerlock.config;

import com.ledgerlock.domain.entity.Role;
import com.ledgerlock.domain.entity.User;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.repository.RoleRepository;
import com.ledgerlock.repository.UserRepository;
import com.ledgerlock.util.LogMasker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;

/**
 * Seeds the initial ADMIN user from environment variables (ADMIN_EMAIL / ADMIN_PASSWORD)
 * when provided, without ever accepting ADMIN registration through public endpoints.
 */
@Component
public class AdminBootstrapInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapInitializer.class);

    private final AdminSeedProperties properties;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrapInitializer(
            AdminSeedProperties properties,
            UserRepository userRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (properties.email() == null || properties.email().isBlank()
                || properties.password() == null || properties.password().isBlank()) {
            log.info("ADMIN_EMAIL / ADMIN_PASSWORD not set; skipping admin user bootstrap");
            return;
        }

        String normalizedEmail = properties.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            log.debug("Seeded admin user '{}' already exists", LogMasker.maskEmail(normalizedEmail));
            return;
        }

        if (properties.password().length() < 12) {
            throw new IllegalStateException("ADMIN_PASSWORD must be at least 12 characters long");
        }

        Role adminRole = roleRepository.findByName(UserRole.ADMIN)
                .orElseThrow(() -> new IllegalStateException("ADMIN role not found in database"));

        String fullName = (properties.fullName() == null || properties.fullName().isBlank())
                ? "LedgerLock Administrator"
                : properties.fullName().trim();

        User admin = new User(
                UUID.randomUUID(),
                normalizedEmail,
                fullName,
                passwordEncoder.encode(properties.password()),
                Set.of(adminRole)
        );
        userRepository.save(admin);
        log.info("Bootstrapped initial ADMIN user '{}'", LogMasker.maskEmail(normalizedEmail));
    }
}
