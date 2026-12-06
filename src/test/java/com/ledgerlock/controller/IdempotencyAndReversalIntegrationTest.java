package com.ledgerlock.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerlock.domain.enums.TransactionStatus;
import com.ledgerlock.domain.enums.TransactionType;
import com.ledgerlock.dto.request.DepositRequest;
import com.ledgerlock.dto.response.TransactionResponse;
import com.ledgerlock.repository.AuditLogRepository;
import com.ledgerlock.repository.LedgerEntryRepository;
import com.ledgerlock.repository.TransactionRepository;
import com.ledgerlock.service.RequestFingerprint;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;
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

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ledgerlock.admin.seed.email=admin.phase4@ledgerlock.dev",
        "ledgerlock.admin.seed.password=AdminSecret123!",
        "ledgerlock.admin.seed.full-name=Phase4 Admin",
        "spring.datasource.hikari.connection-timeout=15000",
        "ledgerlock.rate-limit.login-per-ip-per-minute=200",
        "ledgerlock.rate-limit.login-per-email-per-minute=200",
        "ledgerlock.rate-limit.money-movement-per-user-per-minute=200",
        "ledgerlock.rate-limit.api-per-ip-per-minute=1000"
})
class IdempotencyAndReversalIntegrationTest {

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
    private StringRedisTemplate redisTemplate;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Test
    void twentyParallelRequestsWithSameKeyCreateExactlyOneTransaction() throws Exception {
        AuthSession alice = registerCustomer("parallel.alice@ledgerlock.dev", "Alice Parallel");
        AuthSession bob = registerCustomer("parallel.bob@ledgerlock.dev", "Bob Parallel");

        UUID aliceWallet = createWallet(alice.token(), "Alice USD", "USD");
        UUID bobTarget = createWallet(bob.token(), "Bob USD", "USD");

        deposit(alice.token(), aliceWallet, "1000.00", "seed-parallel-1");

        String idempotencyKey = "parallel-transfer-20x";
        String body = """
                {
                  "fromAccountId": "%s",
                  "toAccountId": "%s",
                  "amount": 125.50,
                  "description": "Parallel idempotent transfer",
                  "reference": "PAR-1"
                }
                """.formatted(aliceWallet, bobTarget);

        int threads = 20;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<TransactionResponse>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                for (int attempt = 0; attempt < 10; attempt++) {
                    HttpHeaders headers = authJsonHeaders(alice.token());
                    headers.set("Idempotency-Key", idempotencyKey);
                    ResponseEntity<String> resp = restTemplate.postForEntity(
                            "/api/v1/transfers", new HttpEntity<>(body, headers), String.class
                    );
                    if (resp.getStatusCode() == HttpStatus.CREATED || resp.getStatusCode() == HttpStatus.OK) {
                        if (resp.getStatusCode() == HttpStatus.OK) {
                            assertThat(resp.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
                        }
                        return objectMapper.readValue(resp.getBody(), TransactionResponse.class);
                    }
                    assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(resp.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNotBlank();
                    Thread.sleep(25L);
                }
                throw new AssertionError("Did not complete within retry budget");
            }));
        }

        ready.await();
        start.countDown();

        List<TransactionResponse> responses = new ArrayList<>();
        for (Future<TransactionResponse> f : futures) {
            responses.add(f.get());
        }
        executor.shutdown();

        UUID expectedTxId = responses.getFirst().id();
        assertThat(responses).allSatisfy(r -> {
            assertThat(r.id()).isEqualTo(expectedTxId);
            assertThat(r.entries()).hasSize(2);
        });

        HttpHeaders replayHeaders = authJsonHeaders(alice.token());
        replayHeaders.set("Idempotency-Key", idempotencyKey);
        ResponseEntity<TransactionResponse> replayResp = restTemplate.postForEntity(
                "/api/v1/transfers", new HttpEntity<>(body, replayHeaders), TransactionResponse.class
        );
        assertThat(replayResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replayResp.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(replayResp.getBody().id()).isEqualTo(expectedTxId);

        assertThat(ledgerEntryRepository.findByTransactionIdOrderByIdAsc(expectedTxId)).hasSize(2);
        assertThat(getBalance(alice.token(), aliceWallet, "cached")).isEqualByComparingTo("874.5000");
        assertThat(getBalance(bob.token(), bobTarget, "cached")).isEqualByComparingTo("125.5000");
    }

    @Test
    void reusingIdempotencyKeyWithDifferentPayloadReturns422() throws Exception {
        AuthSession alice = registerCustomer("mismatch.alice@ledgerlock.dev", "Alice Mismatch");
        UUID aliceWallet = createWallet(alice.token(), "Alice USD", "USD");

        ResponseEntity<TransactionResponse> first = deposit(alice.token(), aliceWallet, "100.00", "mismatch-key");
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        HttpHeaders headers = authJsonHeaders(alice.token());
        headers.set("Idempotency-Key", "mismatch-key");
        ResponseEntity<String> mismatch = restTemplate.postForEntity(
                "/api/v1/deposits",
                new HttpEntity<>("{\"accountId\":\"%s\",\"amount\":999.00}".formatted(aliceWallet), headers),
                String.class
        );
        assertThat(mismatch.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(objectMapper.readTree(mismatch.getBody()).get("code").asText())
                .isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void sameIdempotencyKeyAcrossDifferentUsersDoesNotCollide() throws Exception {
        AuthSession alice = registerCustomer("iso.alice@ledgerlock.dev", "Alice Iso");
        AuthSession bob = registerCustomer("iso.bob@ledgerlock.dev", "Bob Iso");
        UUID aliceWallet = createWallet(alice.token(), "Alice USD", "USD");
        UUID bobWallet = createWallet(bob.token(), "Bob USD", "USD");

        ResponseEntity<TransactionResponse> aliceDep = deposit(alice.token(), aliceWallet, "100.00", "shared-key-1");
        ResponseEntity<TransactionResponse> bobDep = deposit(bob.token(), bobWallet, "200.00", "shared-key-1");

        assertThat(aliceDep.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(bobDep.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(aliceDep.getBody().id()).isNotEqualTo(bobDep.getBody().id());
    }

    @Test
    void failedRequestReleasesRedisKeyAndRetryAfterFundingSucceeds() throws Exception {
        AuthSession alice = registerCustomer("retry.alice@ledgerlock.dev", "Alice Retry");
        UUID aliceWallet = createWallet(alice.token(), "Alice USD", "USD");
        deposit(alice.token(), aliceWallet, "100.00", "retry-seed");

        String retryKey = "retry-after-nsf";
        HttpHeaders nsfHeaders = authJsonHeaders(alice.token());
        nsfHeaders.set("Idempotency-Key", retryKey);
        String withdrawBody = "{\"accountId\":\"%s\",\"amount\":500.00}".formatted(aliceWallet);

        ResponseEntity<String> failedWithdraw = restTemplate.postForEntity(
                "/api/v1/withdrawals", new HttpEntity<>(withdrawBody, nsfHeaders), String.class
        );
        assertThat(failedWithdraw.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(objectMapper.readTree(failedWithdraw.getBody()).get("code").asText())
                .isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(redisTemplate.hasKey("idem:" + alice.userId() + ":" + retryKey)).isFalse();

        deposit(alice.token(), aliceWallet, "500.00", "fund-for-retry");
        ResponseEntity<TransactionResponse> retriedWithdraw = restTemplate.postForEntity(
                "/api/v1/withdrawals", new HttpEntity<>(withdrawBody, nsfHeaders), TransactionResponse.class
        );
        assertThat(retriedWithdraw.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(getBalance(alice.token(), aliceWallet, "cached")).isEqualByComparingTo("100.0000");
    }

    @Test
    void inProgressKeyWithoutCommittedTransactionReturns409WithRetryAfter() throws Exception {
        AuthSession alice = registerCustomer("inflight.alice@ledgerlock.dev", "Alice InFlight");
        UUID aliceWallet = createWallet(alice.token(), "Alice USD", "USD");

        String inFlightKey = "in-flight-key";
        DepositRequest req = new DepositRequest(aliceWallet, new BigDecimal("25.00"), null, null);
        String hash = RequestFingerprint.forDeposit(req);
        redisTemplate.opsForValue().set(
                "idem:" + alice.userId() + ":" + inFlightKey,
                "IN_PROGRESS|" + hash,
                Duration.ofSeconds(60)
        );

        HttpHeaders headers = authJsonHeaders(alice.token());
        headers.set("Idempotency-Key", inFlightKey);
        ResponseEntity<String> conflictResp = restTemplate.postForEntity(
                "/api/v1/deposits",
                new HttpEntity<>("{\"accountId\":\"%s\",\"amount\":25.00}".formatted(aliceWallet), headers),
                String.class
        );
        assertThat(conflictResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflictResp.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
        assertThat(objectMapper.readTree(conflictResp.getBody()).get("code").asText())
                .isEqualTo("IDEMPOTENCY_IN_PROGRESS");
    }

    @Test
    void inProgressKeyWithCommittedTransactionReplaysAndRepairsRedis() throws Exception {
        AuthSession alice = registerCustomer("crash.alice@ledgerlock.dev", "Alice Crash");
        UUID aliceWallet = createWallet(alice.token(), "Alice USD", "USD");

        String key = "crash-recovery-key";
        ResponseEntity<TransactionResponse> created = deposit(alice.token(), aliceWallet, "75.00", key);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        UUID txId = created.getBody().id();

        // Simulate crash between DB commit and Redis COMPLETED update by resetting Redis to IN_PROGRESS
        String hash = RequestFingerprint.forDeposit(new DepositRequest(aliceWallet, new BigDecimal("75.00"), "Deposit", null));
        String redisKey = "idem:" + alice.userId() + ":" + key;
        redisTemplate.opsForValue().set(redisKey, "IN_PROGRESS|" + hash, Duration.ofSeconds(60));

        HttpHeaders headers = authJsonHeaders(alice.token());
        headers.set("Idempotency-Key", key);
        ResponseEntity<TransactionResponse> replay = restTemplate.postForEntity(
                "/api/v1/deposits",
                new HttpEntity<>("""
                        {
                          "accountId": "%s",
                          "amount": 75.00,
                          "description": "Deposit"
                        }
                        """.formatted(aliceWallet), headers),
                TransactionResponse.class
        );
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(replay.getBody().id()).isEqualTo(txId);
        assertThat(redisTemplate.opsForValue().get(redisKey)).startsWith("COMPLETED|" + hash + "|" + txId);
    }

    @Test
    void nonAdminCustomerCannotReverseTransactionAndGets403() throws Exception {
        AuthSession alice = registerCustomer("nonadmin.alice@ledgerlock.dev", "Alice NonAdmin");
        AuthSession bob = registerCustomer("nonadmin.bob@ledgerlock.dev", "Bob NonAdmin");
        UUID aliceWallet = createWallet(alice.token(), "Alice USD", "USD");
        UUID bobWallet = createWallet(bob.token(), "Bob USD", "USD");

        deposit(alice.token(), aliceWallet, "100.00", "nonadmin-seed");
        UUID transferId = transfer(alice.token(), aliceWallet, bobWallet, "40.00", "nonadmin-tx").getBody().id();

        HttpHeaders headers = authJsonHeaders(alice.token());
        headers.set("Idempotency-Key", "nonadmin-rev-attempt");
        ResponseEntity<String> resp = restTemplate.postForEntity(
                "/api/v1/transactions/{id}/reverse",
                new HttpEntity<>("{\"reason\":\"customer attempt\"}", headers),
                String.class,
                transferId
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(objectMapper.readTree(resp.getBody()).get("code").asText()).isEqualTo("FORBIDDEN");
    }

    @Test
    void reversalRestoresBalancesMarksOriginalReversedAndMatchesComputedBalance() throws Exception {
        AuthSession alice = registerCustomer("revok.alice@ledgerlock.dev", "Alice RevOk");
        AuthSession bob = registerCustomer("revok.bob@ledgerlock.dev", "Bob RevOk");
        AuthSession admin = login("admin.phase4@ledgerlock.dev", "AdminSecret123!");
        UUID aliceWallet = createWallet(alice.token(), "Alice USD", "USD");
        UUID bobWallet = createWallet(bob.token(), "Bob USD", "USD");

        deposit(alice.token(), aliceWallet, "300.00", "revok-seed");
        UUID transferId = transfer(alice.token(), aliceWallet, bobWallet, "80.00", "revok-tx").getBody().id();

        HttpHeaders revHeaders = authJsonHeaders(admin.token());
        revHeaders.set("Idempotency-Key", "revok-1");
        ResponseEntity<TransactionResponse> revResp = restTemplate.postForEntity(
                "/api/v1/transactions/{id}/reverse",
                new HttpEntity<>("{\"reason\":\"Erroneous transfer\"}", revHeaders),
                TransactionResponse.class,
                transferId
        );
        assertThat(revResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        TransactionResponse reversalTx = revResp.getBody();
        assertThat(reversalTx.type()).isEqualTo(TransactionType.REVERSAL);
        assertThat(reversalTx.reversalOf()).isEqualTo(transferId);

        assertThat(getBalance(alice.token(), aliceWallet, "cached")).isEqualByComparingTo("300.0000");
        assertThat(getBalance(alice.token(), aliceWallet, "computed")).isEqualByComparingTo("300.0000");
        assertThat(getBalance(bob.token(), bobWallet, "cached")).isEqualByComparingTo("0.0000");
        assertThat(getBalance(bob.token(), bobWallet, "computed")).isEqualByComparingTo("0.0000");

        assertThat(transactionRepository.findById(transferId).orElseThrow().getStatus())
                .isEqualTo(TransactionStatus.REVERSED);
        assertThat(ledgerEntryRepository.findByTransactionIdOrderByIdAsc(transferId)).hasSize(2);
        assertThat(auditLogRepository.findByEntityAndEntityIdOrderByCreatedAtDesc(
                "TRANSACTION", reversalTx.id().toString(), Pageable.unpaged()
        )).isNotEmpty();

        // Idempotent replay of the same reversal key returns 200 OK + Idempotent-Replayed: true
        ResponseEntity<TransactionResponse> replayResp = restTemplate.postForEntity(
                "/api/v1/transactions/{id}/reverse",
                new HttpEntity<>("{\"reason\":\"Erroneous transfer\"}", revHeaders),
                TransactionResponse.class,
                transferId
        );
        assertThat(replayResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replayResp.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(replayResp.getBody().id()).isEqualTo(reversalTx.id());
    }

    @Test
    void reversingAlreadyReversedTransactionReturns409() throws Exception {
        AuthSession alice = registerCustomer("revalready.alice@ledgerlock.dev", "Alice RevAlready");
        AuthSession bob = registerCustomer("revalready.bob@ledgerlock.dev", "Bob RevAlready");
        AuthSession admin = login("admin.phase4@ledgerlock.dev", "AdminSecret123!");
        UUID aliceWallet = createWallet(alice.token(), "Alice USD", "USD");
        UUID bobWallet = createWallet(bob.token(), "Bob USD", "USD");

        deposit(alice.token(), aliceWallet, "200.00", "revalready-seed");
        UUID transferId = transfer(alice.token(), aliceWallet, bobWallet, "50.00", "revalready-tx").getBody().id();

        HttpHeaders firstRev = authJsonHeaders(admin.token());
        firstRev.set("Idempotency-Key", "revalready-1");
        ResponseEntity<TransactionResponse> rev1 = restTemplate.postForEntity(
                "/api/v1/transactions/{id}/reverse",
                new HttpEntity<>("{}", firstRev),
                TransactionResponse.class,
                transferId
        );
        assertThat(rev1.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        HttpHeaders secondRev = authJsonHeaders(admin.token());
        secondRev.set("Idempotency-Key", "revalready-2");
        ResponseEntity<String> rev2 = restTemplate.postForEntity(
                "/api/v1/transactions/{id}/reverse",
                new HttpEntity<>("{}", secondRev),
                String.class,
                transferId
        );
        assertThat(rev2.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(objectMapper.readTree(rev2.getBody()).get("code").asText())
                .isEqualTo("TRANSACTION_ALREADY_REVERSED");
    }

    @Test
    void reversingAReversalTransactionReturns409() throws Exception {
        AuthSession alice = registerCustomer("revofrev.alice@ledgerlock.dev", "Alice RevOfRev");
        AuthSession bob = registerCustomer("revofrev.bob@ledgerlock.dev", "Bob RevOfRev");
        AuthSession admin = login("admin.phase4@ledgerlock.dev", "AdminSecret123!");
        UUID aliceWallet = createWallet(alice.token(), "Alice USD", "USD");
        UUID bobWallet = createWallet(bob.token(), "Bob USD", "USD");

        deposit(alice.token(), aliceWallet, "200.00", "revofrev-seed");
        UUID transferId = transfer(alice.token(), aliceWallet, bobWallet, "50.00", "revofrev-tx").getBody().id();

        HttpHeaders revHeaders = authJsonHeaders(admin.token());
        revHeaders.set("Idempotency-Key", "revofrev-1");
        UUID reversalId = restTemplate.postForEntity(
                "/api/v1/transactions/{id}/reverse",
                new HttpEntity<>("{}", revHeaders),
                TransactionResponse.class,
                transferId
        ).getBody().id();

        HttpHeaders secondHeaders = authJsonHeaders(admin.token());
        secondHeaders.set("Idempotency-Key", "revofrev-2");
        ResponseEntity<String> resp = restTemplate.postForEntity(
                "/api/v1/transactions/{id}/reverse",
                new HttpEntity<>("{}", secondHeaders),
                String.class,
                reversalId
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(objectMapper.readTree(resp.getBody()).get("code").asText())
                .isEqualTo("REVERSAL_NOT_ALLOWED");
    }

    @Test
    void reversalViolatingBalanceRuleReturns409() throws Exception {
        AuthSession alice = registerCustomer("revbal.alice@ledgerlock.dev", "Alice RevBal");
        AuthSession bob = registerCustomer("revbal.bob@ledgerlock.dev", "Bob RevBal");
        AuthSession admin = login("admin.phase4@ledgerlock.dev", "AdminSecret123!");
        UUID aliceWallet = createWallet(alice.token(), "Alice USD", "USD");
        UUID bobWallet = createWallet(bob.token(), "Bob USD", "USD");

        UUID depToReverse = deposit(bob.token(), bobWallet, "100.00", "revbal-dep").getBody().id();
        transfer(bob.token(), bobWallet, aliceWallet, "90.00", "revbal-spend");

        HttpHeaders badRevHeaders = authJsonHeaders(admin.token());
        badRevHeaders.set("Idempotency-Key", "revbal-fail");
        ResponseEntity<String> badRev = restTemplate.postForEntity(
                "/api/v1/transactions/{id}/reverse",
                new HttpEntity<>("{\"reason\":\"Should fail balance rule\"}", badRevHeaders),
                String.class,
                depToReverse
        );
        assertThat(badRev.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        JsonNode json = objectMapper.readTree(badRev.getBody());
        assertThat(json.get("code").asText()).isEqualTo("REVERSAL_BALANCE_VIOLATION");
        assertThat(json.get("detail").asText()).contains("insufficient balance");
    }

    @Test
    void concurrentReversalsAllowExactlyOneToSucceedAndRejectSecondWith409() throws Exception {
        AuthSession alice = registerCustomer("revrace.alice@ledgerlock.dev", "Alice RevRace");
        AuthSession bob = registerCustomer("revrace.bob@ledgerlock.dev", "Bob RevRace");
        AuthSession admin = login("admin.phase4@ledgerlock.dev", "AdminSecret123!");
        UUID aliceWallet = createWallet(alice.token(), "Alice USD", "USD");
        UUID bobWallet = createWallet(bob.token(), "Bob USD", "USD");

        deposit(alice.token(), aliceWallet, "200.00", "revrace-seed");
        UUID transferId = transfer(alice.token(), aliceWallet, bobWallet, "80.00", "revrace-tx").getBody().id();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<String>>> raceFutures = new ArrayList<>();

        for (int i = 0; i < 2; i++) {
            final int idx = i;
            raceFutures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                HttpHeaders revHeaders = authJsonHeaders(admin.token());
                revHeaders.set("Idempotency-Key", "concurrent-rev-" + idx);
                return restTemplate.postForEntity(
                        "/api/v1/transactions/{id}/reverse",
                        new HttpEntity<>("{\"reason\":\"Concurrent reversal\"}", revHeaders),
                        String.class,
                        transferId
                );
            }));
        }
        ready.await();
        start.countDown();

        List<ResponseEntity<String>> raceResults = new ArrayList<>();
        for (Future<ResponseEntity<String>> f : raceFutures) {
            raceResults.add(f.get());
        }
        executor.shutdown();

        assertThat(raceResults.stream().filter(r -> r.getStatusCode() == HttpStatus.CREATED)).hasSize(1);
        assertThat(raceResults.stream().filter(r -> r.getStatusCode() == HttpStatus.CONFLICT)).hasSize(1);
        assertThat(getBalance(alice.token(), aliceWallet, "cached")).isEqualByComparingTo("200.0000");
        assertThat(getBalance(bob.token(), bobWallet, "cached")).isEqualByComparingTo("0.0000");
    }

    @Test
    void globalErrorHandlerReturnsRfc7807WithCodesForProtocolErrors() throws Exception {
        AuthSession alice = registerCustomer("errors.alice@ledgerlock.dev", "Errors Alice");

        ResponseEntity<String> missingHeader = restTemplate.postForEntity(
                "/api/v1/transfers",
                new HttpEntity<>("{}", authJsonHeaders(alice.token())),
                String.class
        );
        assertThat(missingHeader.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(missingHeader.getBody()).get("code").asText()).isEqualTo("MISSING_HEADER");

        HttpHeaders jsonHeaders = authJsonHeaders(alice.token());
        jsonHeaders.set("Idempotency-Key", "bad-json-1");
        ResponseEntity<String> badJson = restTemplate.postForEntity(
                "/api/v1/transfers",
                new HttpEntity<>("{not-valid-json", jsonHeaders),
                String.class
        );
        assertThat(badJson.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(badJson.getBody()).get("code").asText()).isEqualTo("MALFORMED_JSON");

        HttpHeaders textHeaders = new HttpHeaders();
        textHeaders.setBearerAuth(alice.token());
        textHeaders.setContentType(MediaType.TEXT_PLAIN);
        textHeaders.set("Idempotency-Key", "bad-media-1");
        ResponseEntity<String> badMedia = restTemplate.postForEntity(
                "/api/v1/transfers",
                new HttpEntity<>("hello", textHeaders),
                String.class
        );
        assertThat(badMedia.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(objectMapper.readTree(badMedia.getBody()).get("code").asText())
                .isEqualTo("UNSUPPORTED_MEDIA_TYPE");

        ResponseEntity<String> methodNotAllowed = restTemplate.exchange(
                "/api/v1/transfers",
                HttpMethod.DELETE,
                new HttpEntity<>(authJsonHeaders(alice.token())),
                String.class
        );
        assertThat(methodNotAllowed.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(objectMapper.readTree(methodNotAllowed.getBody()).get("code").asText())
                .isEqualTo("METHOD_NOT_ALLOWED");
    }

    private ResponseEntity<TransactionResponse> deposit(
            String token, UUID accountId, String amount, String idempotencyKey
    ) {
        HttpHeaders headers = authJsonHeaders(token);
        headers.set("Idempotency-Key", idempotencyKey);
        String body = """
                {
                  "accountId": "%s",
                  "amount": %s,
                  "description": "Deposit"
                }
                """.formatted(accountId, amount);
        return restTemplate.postForEntity("/api/v1/deposits", new HttpEntity<>(body, headers), TransactionResponse.class);
    }

    private ResponseEntity<TransactionResponse> transfer(
            String token, UUID fromId, UUID toId, String amount, String idempotencyKey
    ) {
        HttpHeaders headers = authJsonHeaders(token);
        headers.set("Idempotency-Key", idempotencyKey);
        String body = """
                {
                  "fromAccountId": "%s",
                  "toAccountId": "%s",
                  "amount": %s,
                  "description": "Transfer"
                }
                """.formatted(fromId, toId, amount);
        return restTemplate.postForEntity("/api/v1/transfers", new HttpEntity<>(body, headers), TransactionResponse.class);
    }

    private BigDecimal getBalance(String token, UUID accountId, String mode) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        ResponseEntity<String> resp = restTemplate.exchange(
                "/api/v1/accounts/{id}/balance?mode=" + mode,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                String.class,
                accountId
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        return objectMapper.readTree(resp.getBody()).get("balance").decimalValue();
    }

    private UUID createWallet(String token, String name, String currency) throws Exception {
        ResponseEntity<String> resp = restTemplate.postForEntity(
                "/api/v1/accounts",
                new HttpEntity<>("""
                        {
                          "name": "%s",
                          "type": "CUSTOMER_WALLET",
                          "currency": "%s",
                          "allowOverdraft": false
                        }
                        """.formatted(name, currency), authJsonHeaders(token)),
                String.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return UUID.fromString(objectMapper.readTree(resp.getBody()).get("id").asText());
    }

    private AuthSession registerCustomer(String email, String fullName) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> resp = restTemplate.postForEntity(
                "/api/v1/auth/register",
                new HttpEntity<>("""
                        {
                          "email": "%s",
                          "fullName": "%s",
                          "password": "Password123!"
                        }
                        """.formatted(email, fullName), headers),
                String.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        return login(email, "Password123!");
    }

    private AuthSession login(String email, String password) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> resp = restTemplate.postForEntity(
                "/api/v1/auth/login",
                new HttpEntity<>("""
                        {
                          "email": "%s",
                          "password": "%s"
                        }
                        """.formatted(email, password), headers),
                String.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = objectMapper.readTree(resp.getBody());
        return new AuthSession(
                UUID.fromString(json.get("user").get("id").asText()),
                json.get("accessToken").asText()
        );
    }

    private HttpHeaders authJsonHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        return headers;
    }

    private record AuthSession(UUID userId, String token) {
    }
}
