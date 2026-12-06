package com.ledgerlock.config;

import com.ledgerlock.domain.entity.Role;
import com.ledgerlock.domain.entity.User;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.repository.RoleRepository;
import com.ledgerlock.repository.UserRepository;
import com.ledgerlock.service.SettlementAccountService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminBootstrapInitializerTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private SettlementAccountService settlementAccountService;

    @Test
    void seedsAdminAndPreCreatesConfiguredSettlementAccounts() {
        AdminSeedProperties seedProps = new AdminSeedProperties(
                "admin@ledgerlock.dev", "VeryStrongAdminPass#1", "Root Admin"
        );
        Role adminRole = new Role(UserRole.ADMIN);

        when(userRepository.existsByEmailIgnoreCase("admin@ledgerlock.dev")).thenReturn(false);
        when(roleRepository.findByName(UserRole.ADMIN)).thenReturn(Optional.of(adminRole));
        when(passwordEncoder.encode("VeryStrongAdminPass#1")).thenReturn("$2a$10$encoded");
        when(userRepository.findAdminUserIds(PageRequest.of(0, 1))).thenReturn(List.of(UUID.randomUUID()));

        AdminBootstrapInitializer initializer = new AdminBootstrapInitializer(
                seedProps,
                userRepository,
                roleRepository,
                passwordEncoder,
                settlementAccountService,
                List.of("USD", "EUR", "INR", "GBP")
        );

        initializer.run(new DefaultApplicationArguments());

        verify(userRepository).save(any(User.class));
        verify(settlementAccountService).getOrCreateSettlementAccountId("USD");
        verify(settlementAccountService).getOrCreateSettlementAccountId("EUR");
        verify(settlementAccountService).getOrCreateSettlementAccountId("INR");
        verify(settlementAccountService).getOrCreateSettlementAccountId("GBP");
    }
}
