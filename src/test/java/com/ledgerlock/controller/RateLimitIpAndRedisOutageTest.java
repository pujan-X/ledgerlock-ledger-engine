package com.ledgerlock.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ledgerlock.admin.seed.email=admin.rlout@ledgerlock.dev",
        "ledgerlock.admin.seed.password=AdminStrongPass123!",
        "ledgerlock.admin.seed.full-name=RL Admin",
        "ledgerlock.rate-limit.login-per-ip-per-minute=5",
        "ledgerlock.rate-limit.login-per-email-per-minute=100",
        "spring.data.redis.timeout=250ms"
})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RateLimitIpAndRedisOutageTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProps(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @Order(1)
    void forwardedHeadersFromTrustedProxyDistinguishClientsAndIgnoreSpoofedPrefix() throws Exception {
        HttpHeaders clientA = new HttpHeaders();
        clientA.setContentType(MediaType.APPLICATION_JSON);
        clientA.set("X-Forwarded-For", "198.51.100.42");

        for (int i = 1; i <= 5; i++) {
            ResponseEntity<String> attempt = restTemplate.postForEntity(
                    "/api/v1/auth/login",
                    new HttpEntity<>("{\"email\":\"xffa" + i + "@ledgerlock.dev\",\"password\":\"WrongPassword#1\"}", clientA),
                    String.class
            );
            assertThat(attempt.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }

        // Attacker injects a spoofed left-most XFF hop ("1.2.3.4, 198.51.100.42"):
        // Tomcat RemoteIpValve walks right-to-left past trusted proxy 127.0.0.1 and picks 198.51.100.42 -> still rate-limited (429).
        HttpHeaders spoofedAttempt = new HttpHeaders();
        spoofedAttempt.setContentType(MediaType.APPLICATION_JSON);
        spoofedAttempt.set("X-Forwarded-For", "1.2.3.4, 198.51.100.42");
        ResponseEntity<String> limited = restTemplate.postForEntity(
                "/api/v1/auth/login",
                new HttpEntity<>("{\"email\":\"xffa6@ledgerlock.dev\",\"password\":\"WrongPassword#1\"}", spoofedAttempt),
                String.class
        );
        assertThat(limited.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(objectMapper.readTree(limited.getBody()).get("code").asText()).isEqualTo("RATE_LIMITED");

        // A different real client behind the same trusted proxy gets its own independent bucket -> 401, not 429.
        HttpHeaders clientB = new HttpHeaders();
        clientB.setContentType(MediaType.APPLICATION_JSON);
        clientB.set("X-Forwarded-For", "203.0.113.20");
        ResponseEntity<String> clientBResp = restTemplate.postForEntity(
                "/api/v1/auth/login",
                new HttpEntity<>("{\"email\":\"xffb1@ledgerlock.dev\",\"password\":\"WrongPassword#1\"}", clientB),
                String.class
        );
        assertThat(clientBResp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @Order(2)
    void loginIpRateLimitStillEnforces5PerMinuteWhenRedisIsDown() throws Exception {
        // Stop Redis before testing IP rate limiting -> must fall back to local Bucket4j, NOT fail open
        redis.stop();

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
