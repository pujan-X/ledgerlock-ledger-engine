package com.ledgerlock.service;

import com.ledgerlock.config.RateLimitProperties;
import com.ledgerlock.domain.entity.Role;
import com.ledgerlock.domain.entity.User;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.dto.request.LoginRequest;
import com.ledgerlock.dto.request.RefreshTokenRequest;
import com.ledgerlock.dto.request.RegisterRequest;
import com.ledgerlock.dto.response.AuthResponse;
import com.ledgerlock.dto.response.RegistrationResponse;
import com.ledgerlock.exception.InvalidTokenException;
import com.ledgerlock.mapper.UserMapper;
import com.ledgerlock.repository.RoleRepository;
import com.ledgerlock.repository.UserRepository;
import com.ledgerlock.security.JwtTokenProvider;
import com.ledgerlock.security.RateLimiterService;
import com.ledgerlock.security.RefreshTokenService;
import com.ledgerlock.util.LogMasker;
import com.ledgerlock.validation.PasswordPolicyValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final String BEARER_TYPE = "Bearer";
    private static final String GENERIC_LOGIN_ERROR = "Invalid email or password";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final RefreshTokenService refreshTokenService;
    private final RateLimiterService rateLimiterService;
    private final RateLimitProperties rateLimitProperties;
    private final PasswordPolicyValidator passwordPolicyValidator;
    private final UserMapper userMapper;
    private final AuditService auditService;
    private final String dummyBcryptHash;

    public AuthService(
            UserRepository userRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider jwtTokenProvider,
            RefreshTokenService refreshTokenService,
            RateLimiterService rateLimiterService,
            RateLimitProperties rateLimitProperties,
            PasswordPolicyValidator passwordPolicyValidator,
            UserMapper userMapper,
            AuditService auditService
    ) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.refreshTokenService = refreshTokenService;
        this.rateLimiterService = rateLimiterService;
        this.rateLimitProperties = rateLimitProperties;
        this.passwordPolicyValidator = passwordPolicyValidator;
        this.userMapper = userMapper;
        this.auditService = auditService;
        this.dummyBcryptHash = passwordEncoder.encode("constant-time-dummy-password-for-unknown-users");
    }

    /**
     * Registers a new customer account without revealing whether the email already exists.
     * Self-registration always assigns CUSTOMER and runs BCrypt hashing in both paths to
     * minimize timing side channels.
     */
    @Transactional
    public RegistrationResponse register(RegisterRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        passwordPolicyValidator.validate(request.password(), normalizedEmail);

        // Always execute BCrypt hashing to keep response timing consistent across new vs existing emails
        String encodedHash = passwordEncoder.encode(request.password());

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            log.info("Registration requested for already-registered email={}", LogMasker.maskEmail(normalizedEmail));
            auditService.record(
                    normalizedEmail,
                    "REGISTER_DUPLICATE_ATTEMPT",
                    "USER",
                    normalizedEmail,
                    Map.of("email", normalizedEmail)
            );
            return RegistrationResponse.accepted();
        }

        Role customerRole = roleRepository.findByName(UserRole.CUSTOMER)
                .orElseThrow(() -> new IllegalStateException("CUSTOMER role not seeded in database"));

        User user = new User(
                UUID.randomUUID(),
                normalizedEmail,
                request.fullName().trim(),
                encodedHash,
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
        return RegistrationResponse.accepted();
    }

    /**
     * Authenticates credentials with per-email rate limiting, temporary lockout on repeated
     * failures, and dummy BCrypt verification for unknown or locked accounts so response bodies
     * and timings remain uniform.
     */
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        rateLimiterService.checkLoginEmailLimit(normalizedEmail);

        Optional<User> userOpt = userRepository.findByEmailIgnoreCase(normalizedEmail);
        if (userOpt.isEmpty()) {
            passwordEncoder.matches(request.password(), dummyBcryptHash);
            log.warn("Failed login attempt for unknown email={}", LogMasker.maskEmail(normalizedEmail));
            auditService.recordNewTransaction(
                    normalizedEmail,
                    "LOGIN_FAILED",
                    "USER",
                    normalizedEmail,
                    Map.of("email", normalizedEmail, "reason", "invalid_credentials")
            );
            throw new BadCredentialsException(GENERIC_LOGIN_ERROR);
        }

        User user = userOpt.get();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (user.isLockedAt(now)) {
            passwordEncoder.matches(request.password(), dummyBcryptHash);
            log.warn("Blocked login attempt for locked account email={}", LogMasker.maskEmail(normalizedEmail));
            auditService.recordNewTransaction(
                    normalizedEmail,
                    "LOGIN_FAILED",
                    "USER",
                    normalizedEmail,
                    Map.of("email", normalizedEmail, "reason", "account_locked")
            );
            throw new BadCredentialsException(GENERIC_LOGIN_ERROR);
        }

        boolean matches = passwordEncoder.matches(request.password(), user.getPasswordHash());
        if (!matches || !user.isEnabled()) {
            boolean lockedNow = user.recordFailedLogin(
                    now,
                    rateLimitProperties.maxFailedLoginAttempts(),
                    Duration.ofMinutes(rateLimitProperties.lockoutMinutes())
            );
            userRepository.save(user);

            if (lockedNow) {
                log.warn("Account locked after {} failed attempts email={}",
                        user.getFailedLoginAttempts(), LogMasker.maskEmail(normalizedEmail));
                auditService.recordNewTransaction(
                        normalizedEmail,
                        "ACCOUNT_LOCKED",
                        "USER",
                        user.getId().toString(),
                        Map.of(
                                "email", normalizedEmail,
                                "failedAttempts", user.getFailedLoginAttempts(),
                                "lockedUntil", user.getLockedUntil().toString()
                        )
                );
            }

            log.warn("Failed login attempt for email={}", LogMasker.maskEmail(normalizedEmail));
            auditService.recordNewTransaction(
                    normalizedEmail,
                    "LOGIN_FAILED",
                    "USER",
                    normalizedEmail,
                    Map.of("email", normalizedEmail, "reason", "invalid_credentials")
            );
            throw new BadCredentialsException(GENERIC_LOGIN_ERROR);
        }

        if (user.getFailedLoginAttempts() > 0 || user.getLockedUntil() != null) {
            user.resetFailedLogins();
            userRepository.save(user);
        }

        auditService.recordNewTransaction(
                user.getEmail(),
                "LOGIN_SUCCESS",
                "USER",
                user.getId().toString(),
                Map.of("email", user.getEmail())
        );

        UUID familyId = UUID.randomUUID();
        String jti = UUID.randomUUID().toString();
        refreshTokenService.createSession(familyId, jti);
        return issueTokens(user, familyId, jti);
    }

    @Transactional(readOnly = true)
    public AuthResponse refresh(RefreshTokenRequest request) {
        JwtTokenProvider.RefreshTokenClaims claims = jwtTokenProvider.parseRefreshToken(request.refreshToken());
        User user = userRepository.findById(claims.userId())
                .orElseThrow(() -> new InvalidTokenException("User associated with refresh token no longer exists"));
        if (!user.isEnabled()) {
            throw new InvalidTokenException("User account is disabled");
        }

        String newJti = UUID.randomUUID().toString();
        refreshTokenService.validateAndRotate(user.getId(), claims.familyId(), claims.jti(), newJti);
        return issueTokens(user, claims.familyId(), newJti);
    }

    public void logout(RefreshTokenRequest request) {
        JwtTokenProvider.RefreshTokenClaims claims = jwtTokenProvider.parseRefreshToken(request.refreshToken());
        refreshTokenService.revokeSession(claims.familyId());
        auditService.recordNewTransaction(
                claims.userId().toString(),
                "USER_LOGOUT",
                "USER",
                claims.userId().toString(),
                Map.of("familyId", claims.familyId().toString())
        );
    }

    private AuthResponse issueTokens(User user, UUID familyId, String jti) {
        String accessToken = jwtTokenProvider.generateAccessToken(user);
        String refreshToken = jwtTokenProvider.generateRefreshToken(user, familyId, jti);
        return new AuthResponse(
                BEARER_TYPE,
                accessToken,
                jwtTokenProvider.getAccessExpirationSeconds(),
                refreshToken,
                userMapper.toResponse(user)
        );
    }
}
