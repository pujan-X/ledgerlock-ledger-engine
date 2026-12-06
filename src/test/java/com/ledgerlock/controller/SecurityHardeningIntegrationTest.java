package com.ledgerlock.controller;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerlock.dto.response.AuthResponse;
import com.ledgerlock.dto.response.RegistrationResponse;
import com.ledgerlock.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ledgerlock.admin.seed.email=admin.sec@ledgerlock.dev",
        "ledgerlock.admin.seed.password=AdminStrongPass123!",
        "ledgerlock.admin.seed.full-name=Security Admin",
        "ledgerlock.rate-limit.login-per-ip-per-minute=100",
        "ledgerlock.rate-limit.login-per-email-per-minute=5",
        "ledgerlock.rate-limit.money-movement-per-user-per-minute=30",
        "ledgerlock.rate-limit.api-per-ip-per-minute=500"
})
class SecurityHardeningIntegrationTest {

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

    @Autowired
    private UserRepository userRepository;

    @Test
    void securityHeadersCorsAndActuatorAdminProtectionEnforced() {
        HttpHeaders originHeaders = new HttpHeaders();
        originHeaders.setOrigin("http://localhost:3000");

        ResponseEntity<String> healthResp = restTemplate.exchange(
                "/actuator/health", HttpMethod.GET, new HttpEntity<>(originHeaders), String.class
        );
        assertThat(healthResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(healthResp.getHeaders().getFirst("Strict-Transport-Security"))
                .contains("max-age=31536000");
        assertThat(healthResp.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(healthResp.getHeaders().getFirst("X-Frame-Options")).isEqualTo("DENY");
        assertThat(healthResp.getHeaders().getFirst("Content-Security-Policy"))
                .contains("default-src 'none'");
        assertThat(healthResp.getHeaders().getFirst("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(healthResp.getHeaders().getFirst("Cache-Control")).contains("no-store");
        assertThat(healthResp.getHeaders().getAccessControlAllowOrigin()).isEqualTo("http://localhost:3000");
        assertThat(healthResp.getHeaders().getAccessControlAllowCredentials()).isFalse();

        // Disallowed origin gets no Access-Control-Allow-Origin
        HttpHeaders evilOriginHeaders = new HttpHeaders();
        evilOriginHeaders.setOrigin("https://evil.example.com");
        ResponseEntity<String> evilResp = restTemplate.exchange(
                "/actuator/health", HttpMethod.GET, new HttpEntity<>(evilOriginHeaders), String.class
        );
        assertThat(evilResp.getHeaders().getAccessControlAllowOrigin()).isNull();

        // Actuator info & metrics require ADMIN (401 anonymous, 403 customer, 200 admin)
        assertThat(restTemplate.getForEntity("/actuator/info", String.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        register("act.customer@ledgerlock.dev", "Act Customer", "StrongPass#2026");
        String customerToken = login("act.customer@ledgerlock.dev", "StrongPass#2026").accessToken();
        HttpHeaders custHeaders = new HttpHeaders();
        custHeaders.setBearerAuth(customerToken);
        assertThat(restTemplate.exchange("/actuator/metrics", HttpMethod.GET, new HttpEntity<>(custHeaders), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        String adminToken = login("admin.sec@ledgerlock.dev", "AdminStrongPass123!").accessToken();
        HttpHeaders adminHeaders = new HttpHeaders();
        adminHeaders.setBearerAuth(adminToken);
        assertThat(restTemplate.exchange("/actuator/metrics", HttpMethod.GET, new HttpEntity<>(adminHeaders), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.OK);

        // Swagger UI in non-prod receives relaxed CSP so UI assets & inline init render, while API stays default-src 'none'
        ResponseEntity<String> swaggerHtml = restTemplate.getForEntity("/swagger-ui/index.html", String.class);
        assertThat(swaggerHtml.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(swaggerHtml.getBody()).contains("Swagger UI");
        String swaggerCsp = swaggerHtml.getHeaders().getFirst("Content-Security-Policy");
        assertThat(swaggerCsp)
                .contains("default-src 'self'")
                .contains("script-src 'self' 'unsafe-inline'")
                .contains("style-src 'self' 'unsafe-inline'")
                .contains("frame-ancestors 'none'");

        ResponseEntity<String> swaggerConfig = restTemplate.getForEntity("/v3/api-docs/swagger-config", String.class);
        assertThat(swaggerConfig.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(swaggerConfig.getHeaders().getFirst("Content-Security-Policy"))
                .contains("default-src 'self'");

        ResponseEntity<String> apiDocs = restTemplate.getForEntity("/v3/api-docs", String.class);
        assertThat(apiDocs.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(apiDocs.getBody()).contains("openapi");

        // Protected API route still strictly enforces default-src 'none'
        ResponseEntity<String> apiResp = restTemplate.exchange(
                "/api/v1/accounts", HttpMethod.GET, new HttpEntity<>(adminHeaders), String.class
        );
        assertThat(apiResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(apiResp.getHeaders().getFirst("Content-Security-Policy"))
                .isEqualTo("default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
    }

    @Test
    void registrationNonEnumerationWeakPasswordPolicyAndIdenticalLoginErrors() throws Exception {
        // Weak passwords rejected
        HttpHeaders jsonHeaders = new HttpHeaders();
        jsonHeaders.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<String> shortPass = restTemplate.postForEntity(
                "/api/v1/auth/register",
                new HttpEntity<>("""
                        {"email":"weak1@ledgerlock.dev","fullName":"Weak","password":"Short123!"}
                        """, jsonHeaders),
                String.class
        );
        assertThat(shortPass.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<String> commonPass = restTemplate.postForEntity(
                "/api/v1/auth/register",
                new HttpEntity<>("""
                        {"email":"weak2@ledgerlock.dev","fullName":"Weak","password":"password1234"}
                        """, jsonHeaders),
                String.class
        );
        assertThat(commonPass.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(commonPass.getBody()).get("code").asText()).isEqualTo("WEAK_PASSWORD");

        ResponseEntity<String> emailInPass = restTemplate.postForEntity(
                "/api/v1/auth/register",
                new HttpEntity<>("""
                        {"email":"alice.policy@ledgerlock.dev","fullName":"Alice","password":"MyAlice.PolicySecret!"}
                        """, jsonHeaders),
                String.class
        );
        assertThat(emailInPass.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(emailInPass.getBody()).get("code").asText()).isEqualTo("WEAK_PASSWORD");

        // Non-enumerating registration: first & duplicate return identical 202 ACCEPTED body
        ResponseEntity<RegistrationResponse> firstReg = register(
                "nonenum@ledgerlock.dev", "Non Enum", "StrongPass#2026"
        );
        ResponseEntity<RegistrationResponse> dupReg = register(
                "nonenum@ledgerlock.dev", "Non Enum", "AnotherStrongPass#2026"
        );
        assertThat(firstReg.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(dupReg.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(dupReg.getBody()).isEqualTo(firstReg.getBody());
        assertThat(userRepository.findByEmailIgnoreCase("nonenum@ledgerlock.dev")).isPresent();

        // Identical error response for unknown email vs wrong password
        ResponseEntity<String> unknownResp = restTemplate.postForEntity(
                "/api/v1/auth/login",
                new HttpEntity<>("{\"email\":\"nobody@ledgerlock.dev\",\"password\":\"WrongPassword#1\"}", jsonHeaders),
                String.class
        );
        ResponseEntity<String> wrongPassResp = restTemplate.postForEntity(
                "/api/v1/auth/login",
                new HttpEntity<>("{\"email\":\"nonenum@ledgerlock.dev\",\"password\":\"WrongPassword#1\"}", jsonHeaders),
                String.class
        );
        assertThat(unknownResp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(wrongPassResp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        JsonNode unknownJson = objectMapper.readTree(unknownResp.getBody());
        JsonNode wrongJson = objectMapper.readTree(wrongPassResp.getBody());
        assertThat(unknownJson.get("title")).isEqualTo(wrongJson.get("title"));
        assertThat(unknownJson.get("detail")).isEqualTo(wrongJson.get("detail"));
        assertThat(unknownJson.get("code")).isEqualTo(wrongJson.get("code"));
    }

    @Test
    void bruteForceLockoutRateLimitingAndLogScrubbing() throws Exception {
        String email = "lockout.user@ledgerlock.dev";
        register(email, "Lockout User", "ValidLongPass#2026");

        Logger rootLogger = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
        logAppender.start();
        rootLogger.addAppender(logAppender);

        try {
            HttpHeaders jsonHeaders = new HttpHeaders();
            jsonHeaders.setContentType(MediaType.APPLICATION_JSON);
            String secretAttempt = "SecretWrongAttempt#999";

            // 5 failed attempts within 1 minute -> triggers 15-minute lockout on 5th failure
            for (int i = 0; i < 5; i++) {
                ResponseEntity<String> fail = restTemplate.postForEntity(
                        "/api/v1/auth/login",
                        new HttpEntity<>("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, secretAttempt), jsonHeaders),
                        String.class
                );
                assertThat(fail.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
                assertThat(objectMapper.readTree(fail.getBody()).get("detail").asText())
                        .isEqualTo("Invalid email or password");
            }

            // 6th attempt within the minute hits per-email Bucket4j rate limit (429 + Retry-After + RATE_LIMITED)
            ResponseEntity<String> rateLimited = restTemplate.postForEntity(
                    "/api/v1/auth/login",
                    new HttpEntity<>("{\"email\":\"%s\",\"password\":\"ValidLongPass#2026\"}".formatted(email), jsonHeaders),
                    String.class
            );
            assertThat(rateLimited.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            assertThat(rateLimited.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNotBlank();
            assertThat(objectMapper.readTree(rateLimited.getBody()).get("code").asText()).isEqualTo("RATE_LIMITED");

            // Verify ACCOUNT_LOCKED audit row written and user is locked in DB
            var lockedUser = userRepository.findByEmailIgnoreCase(email).orElseThrow();
            assertThat(lockedUser.getLockedUntil()).isNotNull();

            String adminToken = login("admin.sec@ledgerlock.dev", "AdminStrongPass123!").accessToken();
            HttpHeaders adminHeaders = new HttpHeaders();
            adminHeaders.setBearerAuth(adminToken);
            ResponseEntity<String> auditResp = restTemplate.exchange(
                    "/api/v1/admin/audit?entity=USER&entityId=" + lockedUser.getId(),
                    HttpMethod.GET,
                    new HttpEntity<>(adminHeaders),
                    String.class
            );
            assertThat(auditResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(auditResp.getBody()).contains("ACCOUNT_LOCKED");

            // Scrubbing check: raw password & raw email must NEVER appear in application logs
            assertThat(logAppender.list).noneSatisfy(event -> {
                assertThat(event.getFormattedMessage()).contains(secretAttempt);
                assertThat(event.getFormattedMessage()).contains(email);
            });
        } finally {
            rootLogger.detachAppender(logAppender);
        }
    }

    @Test
    void refreshRotationDetectsReuseAndLogoutRevokesSession() throws Exception {
        String email = "rotation.user@ledgerlock.dev";
        register(email, "Rotation User", "RotationPass#2026");

        AuthResponse initial = login(email, "RotationPass#2026");
        String refresh1 = initial.refreshToken();

        HttpHeaders jsonHeaders = new HttpHeaders();
        jsonHeaders.setContentType(MediaType.APPLICATION_JSON);

        // 1. Rotate refresh1 -> refresh2
        ResponseEntity<AuthResponse> rotated = restTemplate.postForEntity(
                "/api/v1/auth/refresh",
                new HttpEntity<>("{\"refreshToken\":\"" + refresh1 + "\"}", jsonHeaders),
                AuthResponse.class
        );
        assertThat(rotated.getStatusCode()).isEqualTo(HttpStatus.OK);
        String refresh2 = rotated.getBody().refreshToken();
        assertThat(refresh2).isNotEqualTo(refresh1);

        // 2. Reuse old refresh1 -> 401 AND revokes entire session family (refresh2 is now also dead!)
        ResponseEntity<String> reuseAttempt = restTemplate.postForEntity(
                "/api/v1/auth/refresh",
                new HttpEntity<>("{\"refreshToken\":\"" + refresh1 + "\"}", jsonHeaders),
                String.class
        );
        assertThat(reuseAttempt.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        ResponseEntity<String> postRevokeRefresh2 = restTemplate.postForEntity(
                "/api/v1/auth/refresh",
                new HttpEntity<>("{\"refreshToken\":\"" + refresh2 + "\"}", jsonHeaders),
                String.class
        );
        assertThat(postRevokeRefresh2.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // 3. New login -> logout -> refresh token rejected
        AuthResponse fresh = login(email, "RotationPass#2026");
        ResponseEntity<Void> logoutResp = restTemplate.postForEntity(
                "/api/v1/auth/logout",
                new HttpEntity<>("{\"refreshToken\":\"" + fresh.refreshToken() + "\"}", jsonHeaders),
                Void.class
        );
        assertThat(logoutResp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        ResponseEntity<String> afterLogout = restTemplate.postForEntity(
                "/api/v1/auth/refresh",
                new HttpEntity<>("{\"refreshToken\":\"" + fresh.refreshToken() + "\"}", jsonHeaders),
                String.class
        );
        assertThat(afterLogout.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void bodySizeLimitJsonNestingSortAllowListAndIdempotencyKeyFormatEnforced() throws Exception {
        String email = "parser.user@ledgerlock.dev";
        register(email, "Parser User", "ParserPass#2026");
        String token = login(email, "ParserPass#2026").accessToken();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);

        // 1. Oversized request body (> 64 KB) -> 413 PAYLOAD_TOO_LARGE
        String hugeDescription = "A".repeat(70_000);
        ResponseEntity<String> tooLarge = restTemplate.postForEntity(
                "/api/v1/accounts",
                new HttpEntity<>("{\"name\":\"" + hugeDescription + "\",\"type\":\"CUSTOMER_WALLET\",\"currency\":\"USD\"}", headers),
                String.class
        );
        assertThat(tooLarge.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(objectMapper.readTree(tooLarge.getBody()).get("code").asText()).isEqualTo("PAYLOAD_TOO_LARGE");

        // 2. Deeply nested JSON (> 32 levels) -> 400 MALFORMED_JSON
        String nested = "{\"a\":".repeat(40) + "1" + "}".repeat(40);
        ResponseEntity<String> deepJson = restTemplate.postForEntity(
                "/api/v1/accounts",
                new HttpEntity<>(nested, headers),
                String.class
        );
        assertThat(deepJson.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(deepJson.getBody()).get("code").asText()).isEqualTo("MALFORMED_JSON");

        // 3. Disallowed sort parameter -> 400 INVALID_REQUEST
        ResponseEntity<String> badSort = restTemplate.exchange(
                "/api/v1/accounts?sort=passwordHash,asc",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                String.class
        );
        assertThat(badSort.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // 4. Invalid Idempotency-Key format -> 400 INVALID_IDEMPOTENCY_KEY
        HttpHeaders badKeyHeaders = new HttpHeaders();
        badKeyHeaders.setContentType(MediaType.APPLICATION_JSON);
        badKeyHeaders.setBearerAuth(token);
        badKeyHeaders.set("Idempotency-Key", "bad:key$with*chars");
        ResponseEntity<String> badKeyResp = restTemplate.postForEntity(
                "/api/v1/deposits",
                new HttpEntity<>("{\"accountId\":\"" + UUID.randomUUID() + "\",\"amount\":10.00}", badKeyHeaders),
                String.class
        );
        assertThat(badKeyResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(badKeyResp.getBody()).get("code").asText())
                .isEqualTo("INVALID_IDEMPOTENCY_KEY");
    }

    @Test
    void moneyMovementPerUserRateLimitEnforces30PerMinuteWithRetryAfter() throws Exception {
        String email = "ratelimit.tx@ledgerlock.dev";
        register(email, "Rate Limit Tx", "RateLimitPass#2026");
        String token = login(email, "RateLimitPass#2026").accessToken();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);

        ResponseEntity<String> acctResp = restTemplate.postForEntity(
                "/api/v1/accounts",
                new HttpEntity<>("{\"name\":\"RL Wallet\",\"type\":\"CUSTOMER_WALLET\",\"currency\":\"USD\"}", headers),
                String.class
        );
        assertThat(acctResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String walletId = objectMapper.readTree(acctResp.getBody()).get("id").asText();

        for (int i = 1; i <= 30; i++) {
            HttpHeaders depHeaders = new HttpHeaders();
            depHeaders.setContentType(MediaType.APPLICATION_JSON);
            depHeaders.setBearerAuth(token);
            depHeaders.set("Idempotency-Key", "rl-dep-" + i);
            ResponseEntity<String> resp = restTemplate.postForEntity(
                    "/api/v1/deposits",
                    new HttpEntity<>("{\"accountId\":\"" + walletId + "\",\"amount\":1.00}", depHeaders),
                    String.class
            );
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        }

        HttpHeaders blockedHeaders = new HttpHeaders();
        blockedHeaders.setContentType(MediaType.APPLICATION_JSON);
        blockedHeaders.setBearerAuth(token);
        blockedHeaders.set("Idempotency-Key", "rl-dep-31");
        ResponseEntity<String> blocked = restTemplate.postForEntity(
                "/api/v1/deposits",
                new HttpEntity<>("{\"accountId\":\"" + walletId + "\",\"amount\":1.00}", blockedHeaders),
                String.class
        );
        assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(blocked.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNotBlank();
        assertThat(objectMapper.readTree(blocked.getBody()).get("code").asText()).isEqualTo("RATE_LIMITED");
    }

    private ResponseEntity<RegistrationResponse> register(String email, String fullName, String password) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.postForEntity(
                "/api/v1/auth/register",
                new HttpEntity<>("""
                        {
                          "email": "%s",
                          "fullName": "%s",
                          "password": "%s"
                        }
                        """.formatted(email, fullName, password), headers),
                RegistrationResponse.class
        );
    }

    private AuthResponse login(String email, String password) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<AuthResponse> resp = restTemplate.postForEntity(
                "/api/v1/auth/login",
                new HttpEntity<>("""
                        {
                          "email": "%s",
                          "password": "%s"
                        }
                        """.formatted(email, password), headers),
                AuthResponse.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        return resp.getBody();
    }
}
