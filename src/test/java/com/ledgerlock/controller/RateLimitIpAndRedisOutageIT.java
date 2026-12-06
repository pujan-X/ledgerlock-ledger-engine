package com.ledgerlock.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerlock.support.AbstractPostgresOnlyIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ledgerlock.admin.seed.email=admin.rlout@ledgerlock.dev",
        "ledgerlock.admin.seed.password=AdminStrongPass123!",
        "ledgerlock.admin.seed.full-name=RL Admin",
        "ledgerlock.rate-limit.login-per-ip-per-minute=5",
        "ledgerlock.rate-limit.login-per-email-per-minute=100",
        "spring.data.redis.timeout=250ms"
})
class RateLimitIpAndRedisOutageIT extends AbstractPostgresOnlyIntegrationTest {

    private static final int UNREACHABLE_REDIS_PORT = allocateClosedPort();

    @DynamicPropertySource
    static void unreachableRedisProps(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> UNREACHABLE_REDIS_PORT);
    }

    private static int allocateClosedPort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void loginIpRateLimitStillEnforces5PerMinuteWhenRedisIsDown() throws Exception {
        HttpHeaders jsonHeaders = new HttpHeaders();
        jsonHeaders.setContentType(MediaType.APPLICATION_JSON);

        for (int i = 1; i <= 5; i++) {
            ResponseEntity<String> attempt = restTemplate.postForEntity(
                    "/api/v1/auth/login",
                    new HttpEntity<>("{\"email\":\"user" + i + "@ledgerlock.dev\",\"password\":\"WrongPassword#1\"}", jsonHeaders),
                    String.class
            );
            assertThat(attempt.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }

        // 6th attempt from same IP with a different email hits local fallback IP rate limit -> 429
        ResponseEntity<String> limited = restTemplate.postForEntity(
                "/api/v1/auth/login",
                new HttpEntity<>("{\"email\":\"user6@ledgerlock.dev\",\"password\":\"WrongPassword#1\"}", jsonHeaders),
                String.class
        );
        assertThat(limited.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(limited.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNotBlank();
        assertThat(objectMapper.readTree(limited.getBody()).get("code").asText()).isEqualTo("RATE_LIMITED");
    }
}
