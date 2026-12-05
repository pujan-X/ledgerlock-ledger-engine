package com.ledgerlock.service;

import com.ledgerlock.domain.entity.Role;
import com.ledgerlock.domain.entity.User;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.dto.request.LoginRequest;
import com.ledgerlock.dto.request.RefreshTokenRequest;
import com.ledgerlock.dto.request.RegisterRequest;
import com.ledgerlock.dto.response.AuthResponse;
import com.ledgerlock.exception.DuplicateResourceException;
import com.ledgerlock.exception.InvalidTokenException;
import com.ledgerlock.mapper.UserMapper;
import com.ledgerlock.repository.RoleRepository;
import com.ledgerlock.repository.UserRepository;
import com.ledgerlock.security.JwtTokenProvider;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class AuthService {

    private static final String BEARER_TYPE = "Bearer";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider jwtTokenProvider;
    private final UserMapper userMapper;
    private final AuditService auditService;

    public AuthService(
            UserRepository userRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            AuthenticationManager authenticationManager,
            JwtTokenProvider jwtTokenProvider,
            UserMapper userMapper,
            AuditService auditService
    ) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtTokenProvider = jwtTokenProvider;
        this.userMapper = userMapper;
        this.auditService = auditService;
    }

    /**
     * Registers a new self-service user. Always assigns the CUSTOMER role regardless of any
     * external input; ADMIN accounts are provisioned strictly via environment-seeded bootstrap.
     */
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new DuplicateResourceException("An account with email '" + normalizedEmail + "' already exists");
        }

        Role customerRole = roleRepository.findByName(UserRole.CUSTOMER)
                .orElseThrow(() -> new IllegalStateException("CUSTOMER role not seeded in database"));

        User user = new User(
                UUID.randomUUID(),
                normalizedEmail,
                request.fullName().trim(),
                passwordEncoder.encode(request.password()),
                Set.of(customerRole)
        );
        User saved = userRepository.save(user);
        auditService.record(
                saved.getEmail(),
                "USER_REGISTERED",
                "USER",
                saved.getId().toString(),
                Map.of("email", saved.getEmail())
        );
        return issueTokens(saved);
    }

    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(normalizedEmail, request.password())
            );
        } catch (AuthenticationException ex) {
            auditService.recordNewTransaction(
                    normalizedEmail,
                    "LOGIN_FAILED",
                    "USER",
                    normalizedEmail,
                    Map.of("email", normalizedEmail, "reason", ex.getClass().getSimpleName())
            );
            throw ex;
        }

        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new IllegalStateException("Authenticated user missing from database"));

        auditService.recordNewTransaction(
                user.getEmail(),
                "LOGIN_SUCCESS",
                "USER",
                user.getId().toString(),
                Map.of("email", user.getEmail())
        );
        return issueTokens(user);
    }

    @Transactional(readOnly = true)
    public AuthResponse refresh(RefreshTokenRequest request) {
        UUID userId = jwtTokenProvider.parseRefreshTokenUserId(request.refreshToken());
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InvalidTokenException("User associated with refresh token no longer exists"));
        if (!user.isEnabled()) {
            throw new InvalidTokenException("User account is disabled");
        }
        return issueTokens(user);
    }

    private AuthResponse issueTokens(User user) {
        String accessToken = jwtTokenProvider.generateAccessToken(user);
        String refreshToken = jwtTokenProvider.generateRefreshToken(user);
        return new AuthResponse(
                BEARER_TYPE,
                accessToken,
                jwtTokenProvider.getAccessExpirationSeconds(),
                refreshToken,
                userMapper.toResponse(user)
        );
    }
}
