package com.ledgerlock.service;

import com.ledgerlock.config.JwtProperties;
import com.ledgerlock.config.RateLimitProperties;
import com.ledgerlock.domain.entity.Role;
import com.ledgerlock.domain.entity.User;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.dto.request.RefreshTokenRequest;
import com.ledgerlock.dto.request.RegisterRequest;
import com.ledgerlock.dto.response.RegistrationResponse;
import com.ledgerlock.exception.InvalidTokenException;
import com.ledgerlock.mapper.UserMapper;
import com.ledgerlock.repository.RoleRepository;
import com.ledgerlock.repository.UserRepository;
import com.ledgerlock.security.JwtTokenProvider;
import com.ledgerlock.security.RateLimiterService;
import com.ledgerlock.security.RefreshTokenService;
import com.ledgerlock.validation.PasswordPolicyValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private RateLimiterService rateLimiterService;

    @Mock
    private AuditService auditService;

    private PasswordEncoder passwordEncoder;
    private JwtTokenProvider jwtTokenProvider;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        jwtTokenProvider = new JwtTokenProvider(
                new JwtProperties("0123456789abcdef0123456789abcdef0123456789abcdef", 900_000L, 604_800_000L)
        );
        authService = new AuthService(
                userRepository,
                roleRepository,
                passwordEncoder,
                jwtTokenProvider,
                refreshTokenService,
                rateLimiterService,
                new RateLimitProperties(5, 5, 30, 120, 5, 15),
                new PasswordPolicyValidator(),
                new UserMapper(),
                auditService
        );
    }

    @Test
    void registerAlwaysAssignsCustomerRoleAndHashesPasswordWithBcrypt() {
        when(userRepository.existsByEmailIgnoreCase("alice@ledgerlock.dev")).thenReturn(false);
        when(roleRepository.findByName(UserRole.CUSTOMER)).thenReturn(Optional.of(new Role(UserRole.CUSTOMER)));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        RegistrationResponse response = authService.register(
                new RegisterRequest("  Alice@LedgerLock.dev ", "Alice Smith", "StrongPass123!")
        );

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        User saved = userCaptor.getValue();

        assertThat(saved.getEmail()).isEqualTo("alice@ledgerlock.dev");
        assertThat(passwordEncoder.matches("StrongPass123!", saved.getPasswordHash())).isTrue();
        assertThat(saved.getRoles()).extracting(Role::getName).containsExactly(UserRole.CUSTOMER);
        assertThat(response.status()).isEqualTo("ACCEPTED");
    }

    @Test
    void registerReturnsIdenticalGenericResponseForDuplicateEmailWithoutCreatingDuplicate() {
        when(userRepository.existsByEmailIgnoreCase("dup@ledgerlock.dev")).thenReturn(true);

        RegistrationResponse response = authService.register(
                new RegisterRequest("dup@ledgerlock.dev", "Dup User", "StrongPass123!")
        );

        assertThat(response).isEqualTo(RegistrationResponse.accepted());
        verify(userRepository, never()).save(any());
    }

    @Test
    void refreshRejectsDisabledUser() {
        UUID userId = UUID.randomUUID();
        User disabled = new User(userId, "disabled@ledgerlock.dev", "Disabled", "hash", Set.of(new Role(UserRole.CUSTOMER)));
        disabled.setEnabled(false);

        String refreshToken = jwtTokenProvider.generateRefreshToken(disabled);
        when(userRepository.findById(userId)).thenReturn(Optional.of(disabled));

        assertThatThrownBy(() -> authService.refresh(new RefreshTokenRequest(refreshToken)))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("disabled");
    }
}
