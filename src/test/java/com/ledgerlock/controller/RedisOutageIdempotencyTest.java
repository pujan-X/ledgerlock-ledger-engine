package com.ledgerlock.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerlock.dto.response.TransactionResponse;
import com.ledgerlock.repository.LedgerEntryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that when Redis is completely unavailable (container stopped), both sequential and
 * parallel requests with the same Idempotency-Key succeed via PostgreSQL's
 * (initiated_by, idempotency_key) unique constraint without duplicate transactions or 500 errors.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ledgerlock.admin.seed.email=admin.outage@ledgerlock.dev",
        "ledgerlock.admin.seed.password=AdminSecret123!",
        "ledgerlock.admin.seed.full-name=Outage Admin",
        "spring.data.redis.timeout=250ms",
        "spring.datasource.hikari.connection-timeout=15000",
        "ledgerlock.rate-limit.login-per-ip-per-minute=200",
        "ledgerlock.rate-limit.money-movement-per-user-per-minute=200",
        "ledgerlock.rate-limit.api-per-ip-per-minute=1000"
})
class RedisOutageIdempotencyTest {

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
    private LedgerEntryRepository ledgerEntryRepository;

    @BeforeEach
    void stopRedis() {
        if (redis.isRunning()) {
            redis.stop();
        }
    }

    @Test
    void sequentialOutageRequestsReplayAndRejectMismatchViaPostgres() throws Exception {
        String token = registerAndGetToken("outage.seq@ledgerlock.dev", "Outage Seq");
        UUID walletId = createWallet(token, "Alice Outage Wallet");

        String body = """
                {
                  "accountId": "%s",
                  "amount": 150.00,
                  "description": "Redis outage deposit"
                }
                """.formatted(walletId);

        HttpHeaders depHeaders = authJsonHeaders(token);
        depHeaders.set("Idempotency-Key", "outage-seq-key");

        ResponseEntity<TransactionResponse> first = restTemplate.postForEntity(
                "/api/v1/deposits", new HttpEntity<>(body, depHeaders), TransactionResponse.class
        );
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        UUID txId = first.getBody().id();

        ResponseEntity<TransactionResponse> replay = restTemplate.postForEntity(
                "/api/v1/deposits", new HttpEntity<>(body, depHeaders), TransactionResponse.class
        );
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(replay.getBody().id()).isEqualTo(txId);

        ResponseEntity<String> mismatch = restTemplate.postForEntity(
                "/api/v1/deposits",
                new HttpEntity<>("{\"accountId\":\"%s\",\"amount\":999.00}".formatted(walletId), depHeaders),
                String.class
        );
        assertThat(mismatch.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        JsonNode mismatchJson = objectMapper.readTree(mismatch.getBody());
        assertThat(mismatchJson.get("code").asText()).isEqualTo("IDEMPOTENCY_KEY_REUSED");

        assertThat(ledgerEntryRepository.computeBalanceByAccountId(walletId))
                .isEqualByComparingTo("150.0000");
    }

    @Test
    void parallelRequestsWithSameKeyWhileRedisIsStoppedCreateExactlyOneTransaction() throws Exception {
        String aliceToken = registerAndGetToken("outage.par.alice@ledgerlock.dev", "Outage Par Alice");
        String bobToken = registerAndGetToken("outage.par.bob@ledgerlock.dev", "Outage Par Bob");

        UUID aliceWallet = createWallet(aliceToken, "Alice Outage Parallel");
        UUID bobWallet = createWallet(bobToken, "Bob Outage Parallel");

        // Fund Alice while Redis is down
        HttpHeaders seedHeaders = authJsonHeaders(aliceToken);
        seedHeaders.set("Idempotency-Key", "outage-par-seed");
        ResponseEntity<TransactionResponse> seed = restTemplate.postForEntity(
                "/api/v1/deposits",
                new HttpEntity<>("{\"accountId\":\"%s\",\"amount\":500.00}".formatted(aliceWallet), seedHeaders),
                TransactionResponse.class
        );
        assertThat(seed.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        int threads = 20;
        String sharedKey = "outage-parallel-20x";
        String transferBody = """
                {
                  "fromAccountId": "%s",
                  "toAccountId": "%s",
                  "amount": 75.00,
                  "description": "Parallel outage transfer"
                }
                """.formatted(aliceWallet, bobWallet);

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<TransactionResponse>>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                HttpHeaders headers = authJsonHeaders(aliceToken);
                headers.set("Idempotency-Key", sharedKey);
                return restTemplate.postForEntity(
                        "/api/v1/transfers", new HttpEntity<>(transferBody, headers), TransactionResponse.class
                );
            }));
        }

        ready.await();
        start.countDown();

        List<ResponseEntity<TransactionResponse>> responses = new ArrayList<>();
        for (Future<ResponseEntity<TransactionResponse>> f : futures) {
            responses.add(f.get());
        }
        executor.shutdown();

        // Only DB unique constraint protects here: 1 CREATED + 9 OK (Idempotent-Replayed: true), zero 500s
        assertThat(responses).allSatisfy(r ->
                assertThat(r.getStatusCode()).isIn(HttpStatus.CREATED, HttpStatus.OK)
        );
        assertThat(responses.stream().filter(r -> r.getStatusCode() == HttpStatus.CREATED)).hasSize(1);
        assertThat(responses.stream().filter(r -> r.getStatusCode() == HttpStatus.OK)).hasSize(threads - 1);

        UUID expectedTxId = responses.getFirst().getBody().id();
        assertThat(responses).allSatisfy(r -> assertThat(r.getBody().id()).isEqualTo(expectedTxId));

        assertThat(ledgerEntryRepository.findByTransactionIdOrderByIdAsc(expectedTxId)).hasSize(2);
        assertThat(ledgerEntryRepository.computeBalanceByAccountId(aliceWallet))
                .isEqualByComparingTo("425.0000");
        assertThat(ledgerEntryRepository.computeBalanceByAccountId(bobWallet))
                .isEqualByComparingTo("75.0000");
    }

    private String registerAndGetToken(String email, String fullName) throws Exception {
        HttpHeaders regHeaders = new HttpHeaders();
        regHeaders.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> regResp = restTemplate.postForEntity(
                "/api/v1/auth/register",
                new HttpEntity<>("""
                        {
                          "email": "%s",
                          "fullName": "%s",
                          "password": "Password123!"
                        }
                        """.formatted(email, fullName), regHeaders),
                String.class
        );
        assertThat(regResp.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);

        ResponseEntity<String> loginResp = restTemplate.postForEntity(
                "/api/v1/auth/login",
                new HttpEntity<>("""
                        {
                          "email": "%s",
                          "password": "Password123!"
                        }
                        """.formatted(email), regHeaders),
                String.class
        );
        assertThat(loginResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        return objectMapper.readTree(loginResp.getBody()).get("accessToken").asText();
    }

    private UUID createWallet(String token, String name) throws Exception {
        ResponseEntity<String> acctResp = restTemplate.postForEntity(
                "/api/v1/accounts",
                new HttpEntity<>("""
                        {
                          "name": "%s",
                          "type": "CUSTOMER_WALLET",
                          "currency": "USD",
                          "allowOverdraft": false
                        }
                        """.formatted(name), authJsonHeaders(token)),
                String.class
        );
        assertThat(acctResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return UUID.fromString(objectMapper.readTree(acctResp.getBody()).get("id").asText());
    }

    private HttpHeaders authJsonHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        return headers;
    }
}
