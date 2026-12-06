package com.ledgerlock.config;

import com.ledgerlock.domain.entity.Role;
import com.ledgerlock.domain.entity.User;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.repository.RoleRepository;
import com.ledgerlock.repository.UserRepository;
import com.ledgerlock.service.SettlementAccountService;
import com.ledgerlock.util.LogMasker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Seeds the initial ADMIN user from environment variables (ADMIN_EMAIL / ADMIN_PASSWORD)
 * when provided and pre-provisions system settlement accounts for configured bootstrap currencies
 * so hot-path first deposits avoid unnecessary contention.
 */
@Component
public class AdminBootstrapInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapInitializer.class);

    private final AdminSeedProperties properties;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final SettlementAccountService settlementAccountService;
    private final List<String> bootstrapCurrencies;

    public AdminBootstrapInitializer(
            AdminSeedProperties properties,
            UserRepository userRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            SettlementAccountService settlementAccountService,
            @Value("${ledgerlock.settlement.bootstrap-currencies:USD,EUR,INR,GBP}") List<String> bootstrapCurrencies
    ) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.settlementAccountService = settlementAccountService;
        this.bootstrapCurrencies = bootstrapCurrencies == null ? List.of() : bootstrapCurrencies;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedAdminIfConfigured();
        bootstrapSettlementAccounts();
    }

    private void seedAdminIfConfigured() {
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

    private void bootstrapSettlementAccounts() {
        if (bootstrapCurrencies.isEmpty()) {
            return;
        }
        if (userRepository.findAdminUserIds(PageRequest.of(0, 1)).isEmpty()) {
            log.debug("No ADMIN user present; deferring settlement account bootstrap");
            return;
        }
        for (String rawCurrency : bootstrapCurrencies) {
            if (rawCurrency == null || rawCurrency.isBlank()) {
                continue;
            }
            String currency = rawCurrency.trim().toUpperCase();
            settlementAccountService.getOrCreateSettlementAccountId(currency);
            log.debug("Verified system settlement account for currency={}", currency);
        }
    }
}
