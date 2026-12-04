package com.ledgerlock.security;

import com.ledgerlock.config.JwtProperties;
import com.ledgerlock.domain.entity.Role;
import com.ledgerlock.domain.entity.User;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.exception.InvalidTokenException;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenProviderTest {

    private static final String VALID_SECRET = "0123456789abcdef0123456789abcdef0123456789abcdef";

    @Test
    void rejectsSecretShorterThan256Bits() {
        JwtProperties weakProps = new JwtProperties("too-short-secret", 900_000L, 604_800_000L);
        assertThatThrownBy(() -> new JwtTokenProvider(weakProps))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("256 bits");
    }

    @Test
    void generatesAndParsesAccessTokenWithUserIdAndRoles() {
        JwtTokenProvider provider = new JwtTokenProvider(new JwtProperties(VALID_SECRET, 900_000L, 604_800_000L));
        UUID userId = UUID.randomUUID();
        User user = new User(userId, "alice@ledgerlock.dev", "Alice", "hash", Set.of(new Role(UserRole.CUSTOMER)));

        String accessToken = provider.generateAccessToken(user);
        LedgerUserPrincipal principal = provider.parseAccessToken(accessToken);

        assertThat(principal.getUserId()).isEqualTo(userId);
        assertThat(principal.getEmail()).isEqualTo("alice@ledgerlock.dev");
        assertThat(principal.getRoles()).containsExactly(UserRole.CUSTOMER);
    }

    @Test
    void rejectsTamperedToken() {
        JwtTokenProvider provider = new JwtTokenProvider(new JwtProperties(VALID_SECRET, 900_000L, 604_800_000L));
        User user = new User(UUID.randomUUID(), "bob@ledgerlock.dev", "Bob", "hash", Set.of(new Role(UserRole.CUSTOMER)));

        String token = provider.generateAccessToken(user);
        String tampered = token.substring(0, token.length() - 4) + "XXXX";

        assertThatThrownBy(() -> provider.parseAccessToken(tampered))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void rejectsExpiredAccessToken() {
        JwtTokenProvider shortLived = new JwtTokenProvider(new JwtProperties(VALID_SECRET, 1L, 604_800_000L));
        User user = new User(UUID.randomUUID(), "exp@ledgerlock.dev", "Exp", "hash", Set.of(new Role(UserRole.CUSTOMER)));

        String token = shortLived.generateAccessToken(user);
        try {
            Thread.sleep(15L);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }

        assertThatThrownBy(() -> shortLived.parseAccessToken(token))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void preventsTokenTypeConfusionBetweenAccessAndRefresh() {
        JwtTokenProvider provider = new JwtTokenProvider(new JwtProperties(VALID_SECRET, 900_000L, 604_800_000L));
        User user = new User(UUID.randomUUID(), "mix@ledgerlock.dev", "Mix", "hash", Set.of(new Role(UserRole.CUSTOMER)));

        String accessToken = provider.generateAccessToken(user);
        String refreshToken = provider.generateRefreshToken(user);

        assertThatThrownBy(() -> provider.parseAccessToken(refreshToken))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("access token");
        assertThatThrownBy(() -> provider.parseRefreshTokenUserId(accessToken))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("refresh token");
    }
}
