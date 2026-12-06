package com.ledgerlock.concurrency;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.domain.entity.User;
import com.ledgerlock.domain.enums.AccountType;
import com.ledgerlock.domain.enums.ReconciliationStatus;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.dto.request.CreateAccountRequest;
import com.ledgerlock.dto.request.DepositRequest;
import com.ledgerlock.dto.request.ReverseTransactionRequest;
import com.ledgerlock.dto.request.TransferRequest;
import com.ledgerlock.dto.request.WithdrawalRequest;
import com.ledgerlock.dto.response.AuthResponse;
import com.ledgerlock.dto.response.ReconciliationReportResponse;
import com.ledgerlock.dto.response.TransactionResponse;
import com.ledgerlock.exception.InsufficientFundsException;
import com.ledgerlock.exception.ReversalBalanceViolationException;
import com.ledgerlock.exception.TransactionAlreadyReversedException;
import com.ledgerlock.repository.AccountRepository;
import com.ledgerlock.repository.LedgerEntryRepository;
import com.ledgerlock.repository.TransactionRepository;
import com.ledgerlock.repository.UserRepository;
import com.ledgerlock.security.LedgerUserPrincipal;
import com.ledgerlock.service.AccountService;
import com.ledgerlock.service.LedgerService;
import com.ledgerlock.service.ReconciliationService;
import com.ledgerlock.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Full 6-scenario concurrency suite proving deadlock-free lock ordering, zero overdrafts,
 * dual-layer idempotency deduplication, safe reversal-vs-spend races, and snapshot-consistent
 * reconciliation under active mutation.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ledgerlock.admin.seed.email=admin.conc@ledgerlock.dev",
        "ledgerlock.admin.seed.password=AdminStrongPass123!",
        "ledgerlock.admin.seed.full-name=Concurrency Admin",
        "spring.datasource.hikari.maximum-pool-size=32",
        "spring.datasource.hikari.minimum-idle=4",
        "spring.datasource.hikari.connection-timeout=60000",
        "server.tomcat.threads.max=200",
        "server.tomcat.accept-count=200",
        "ledgerlock.rate-limit.login-per-ip-per-minute=10000",
        "ledgerlock.rate-limit.login-per-email-per-minute=10000",
        "ledgerlock.rate-limit.money-movement-per-user-per-minute=10000",
        "ledgerlock.rate-limit.api-per-ip-per-minute=10000"
})
class ConcurrencySuiteIT extends AbstractIntegrationTest {

    private static final int ITERATIONS = Integer.getInteger("concurrency.iterations", 1);

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private AccountService accountService;

    @Autowired
    private LedgerService ledgerService;

    @Autowired
    private ReconciliationService reconciliationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void overdraftRace50ThreadsWithdraw10From100Balance() throws Exception {
        runIterations(() -> {
            String token = registerAndLogin("overdraft.race@ledgerlock.dev", "Overdraft Racer", "StrongPass#2026");
            UUID walletId = createWalletViaHttp(token, "Race Wallet", "USD");

            ResponseEntity<TransactionResponse> seedResp = restTemplate.postForEntity(
                    "/api/v1/deposits",
                    new HttpEntity<>(
                            "{\"accountId\":\"%s\",\"amount\":100.00,\"description\":\"Seed 100\"}".formatted(walletId),
                            authHeaders(token, "seed-overdraft")
                    ),
                    TransactionResponse.class
            );
            assertThat(seedResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);

            int threads = 50;
            AtomicInteger succeeded = new AtomicInteger();
            AtomicInteger insufficientFunds = new AtomicInteger();
            ConcurrentLinkedQueue<String> unexpectedResponses = new ConcurrentLinkedQueue<>();

            runConcurrently(threads, 60, threadIdx -> {
                ResponseEntity<String> resp = restTemplate.postForEntity(
                        "/api/v1/withdrawals",
                        new HttpEntity<>(
                                "{\"accountId\":\"%s\",\"amount\":10.00,\"description\":\"Race w-%d\"}"
                                        .formatted(walletId, threadIdx),
                                authHeaders(token, "race-w-" + threadIdx)
                        ),
                        String.class
                );
                if (resp.getStatusCode() == HttpStatus.CREATED) {
                    succeeded.incrementAndGet();
                } else if (resp.getStatusCode() == HttpStatus.UNPROCESSABLE_ENTITY) {
                    JsonNode json = objectMapper.readTree(resp.getBody());
                    if ("INSUFFICIENT_FUNDS".equals(json.path("code").asText())) {
                        insufficientFunds.incrementAndGet();
                    } else {
                        unexpectedResponses.add("422/" + resp.getBody());
                    }
                } else {
                    unexpectedResponses.add(resp.getStatusCode() + "/" + resp.getBody());
                }
            });

            assertThat(unexpectedResponses).isEmpty();
            assertThat(succeeded.get()).isEqualTo(10);
            assertThat(insufficientFunds.get()).isEqualTo(40);
            assertWalletAndReconciliationInvariants(List.of(walletId), BigDecimal.ZERO);
        });
    }

    @Test
    void opposingTransfers100ThreadsMultipleRoundsHaveZeroDeadlocksAndConserveMoney() throws Exception {
        runIterations(() -> {
            LedgerUserPrincipal admin = adminPrincipal();
            UUID accountA = createWalletViaService(admin, "Account A", "USD");
            UUID accountB = createWalletViaService(admin, "Account B", "USD");

            BigDecimal initialEach = new BigDecimal("10000.0000");
            ledgerService.deposit(new DepositRequest(accountA, initialEach, "Seed A", "SEED-A"), "opp-seed-a", admin);
            ledgerService.deposit(new DepositRequest(accountB, initialEach, "Seed B", "SEED-B"), "opp-seed-b", admin);

            int threads = 100;
            int rounds = 3;
            AtomicInteger transferCount = new AtomicInteger();

            runConcurrently(threads, 60, threadIdx -> {
                boolean forward = (threadIdx % 2 == 0);
                UUID from = forward ? accountA : accountB;
                UUID to = forward ? accountB : accountA;
                BigDecimal amount = forward ? new BigDecimal("7.00") : new BigDecimal("5.00");

                for (int round = 0; round < rounds; round++) {
                    ledgerService.transfer(
                            new TransferRequest(from, to, amount, "Opposing race", "OPP-" + threadIdx + "-" + round),
                            "opp-tx-" + threadIdx + "-" + round,
                            admin
                    );
                    transferCount.incrementAndGet();
                }
            });

            assertThat(transferCount.get()).isEqualTo(threads * rounds);
            assertWalletAndReconciliationInvariants(List.of(accountA, accountB), new BigDecimal("20000.0000"));
        });
    }

    @Test
    void manyAccounts200ThreadsMixedDepositsWithdrawalsAndTransfersConserveAllInvariants() throws Exception {
        runIterations(() -> {
            LedgerUserPrincipal admin = adminPrincipal();
            int accountCount = 10;
            BigDecimal initialEach = new BigDecimal("1000.0000");
            List<UUID> accountIds = new ArrayList<>(accountCount);

            for (int i = 0; i < accountCount; i++) {
                UUID id = createWalletViaService(admin, "Many-" + i, "USD");
                ledgerService.deposit(new DepositRequest(id, initialEach, "Seed " + i, "MANY-SEED-" + i), "many-seed-" + i, admin);
                accountIds.add(id);
            }

            AtomicReference<BigDecimal> netExternalFlow = new AtomicReference<>(BigDecimal.ZERO);
            int threads = 200;
            int opsPerThread = 2;

            runConcurrently(threads, 90, threadIdx -> {
                ThreadLocalRandom random = ThreadLocalRandom.current();
                for (int op = 0; op < opsPerThread; op++) {
                    int kind = random.nextInt(3);
                    BigDecimal amount = BigDecimal.valueOf(random.nextInt(1, 25))
                            .setScale(4);
                    String key = "many-op-" + threadIdx + "-" + op;

                    if (kind == 0) {
                        UUID target = accountIds.get(random.nextInt(accountCount));
                        ledgerService.deposit(new DepositRequest(target, amount, "Chaos dep", "D-" + key), key, admin);
                        netExternalFlow.accumulateAndGet(amount, BigDecimal::add);
                    } else if (kind == 1) {
                        UUID source = accountIds.get(random.nextInt(accountCount));
                        try {
                            ledgerService.withdrawal(new WithdrawalRequest(source, amount, "Chaos wd", "W-" + key), key, admin);
                            netExternalFlow.accumulateAndGet(amount.negate(), BigDecimal::add);
                        } catch (InsufficientFundsException expected) {
                            // Expected if a randomly chosen account dipped below amount
                        }
                    } else {
                        int fromIdx = random.nextInt(accountCount);
                        int toIdx = (fromIdx + 1 + random.nextInt(accountCount - 1)) % accountCount;
                        try {
                            ledgerService.transfer(
                                    new TransferRequest(accountIds.get(fromIdx), accountIds.get(toIdx), amount, "Chaos tx", "T-" + key),
                                    key,
                                    admin
                            );
                        } catch (InsufficientFundsException expected) {
                            // Expected if source account lacked funds at lock time
                        }
                    }
                }
            });

            BigDecimal expectedTotal = initialEach.multiply(BigDecimal.valueOf(accountCount)).add(netExternalFlow.get());
            assertWalletAndReconciliationInvariants(accountIds, expectedTotal);
        });
    }

    @Test
    void idempotencyStorm50Threads10KeysCreateExactly10Transactions() throws Exception {
        runIterations(() -> {
            String token = registerAndLogin("idem.storm@ledgerlock.dev", "Idem Storm", "StrongPass#2026");
            UUID walletId = createWalletViaHttp(token, "Storm Wallet", "USD");

            int threads = 50;
            int distinctKeys = 10;
            AtomicInteger createdCount = new AtomicInteger();
            AtomicInteger replayOrConflictCount = new AtomicInteger();
            ConcurrentLinkedQueue<String> unexpectedResponses = new ConcurrentLinkedQueue<>();

            runConcurrently(threads, 60, threadIdx -> {
                int bucket = threadIdx % distinctKeys;
                ResponseEntity<String> resp = restTemplate.postForEntity(
                        "/api/v1/deposits",
                        new HttpEntity<>(
                                "{\"accountId\":\"%s\",\"amount\":25.00,\"description\":\"Storm dep\",\"reference\":\"STORM-%d\"}"
                                        .formatted(walletId, bucket),
                                authHeaders(token, "storm-key-" + bucket)
                        ),
                        String.class
                );
                if (resp.getStatusCode() == HttpStatus.CREATED) {
                    createdCount.incrementAndGet();
                } else if (resp.getStatusCode() == HttpStatus.OK || resp.getStatusCode() == HttpStatus.CONFLICT) {
                    replayOrConflictCount.incrementAndGet();
                } else {
                    unexpectedResponses.add(resp.getStatusCode() + "/" + resp.getBody());
                }
            });

            assertThat(unexpectedResponses).isEmpty();
            assertThat(createdCount.get()).isEqualTo(distinctKeys);
            assertThat(createdCount.get() + replayOrConflictCount.get()).isEqualTo(threads);
            assertThat(transactionRepository.count()).isEqualTo(distinctKeys);
            assertWalletAndReconciliationInvariants(List.of(walletId), new BigDecimal("250.0000"));
        });
    }

    @Test
    void reversalVsTransferRaceNeverProducesNegativeNonOverdraftBalance() throws Exception {
        runIterations(() -> {
            String adminToken = login("admin.conc@ledgerlock.dev", "AdminStrongPass123!");
            String userToken = registerAndLogin("race.rev@ledgerlock.dev", "Rev Race", "StrongPass#2026");

            int pairCount = 10;
            List<UUID> aliceIds = new ArrayList<>(pairCount);
            List<UUID> bobIds = new ArrayList<>(pairCount);
            List<UUID> charlieIds = new ArrayList<>(pairCount);
            List<UUID> transferTxIds = new ArrayList<>(pairCount);
            List<UUID> allWallets = new ArrayList<>(pairCount * 3);

            for (int i = 0; i < pairCount; i++) {
                UUID alice = createWalletViaHttp(userToken, "Alice-" + i, "USD");
                UUID bob = createWalletViaHttp(userToken, "Bob-" + i, "USD");
                UUID charlie = createWalletViaHttp(userToken, "Charlie-" + i, "USD");

                ResponseEntity<TransactionResponse> dep = restTemplate.postForEntity(
                        "/api/v1/deposits",
                        new HttpEntity<>("{\"accountId\":\"%s\",\"amount\":100.00}".formatted(alice),
                                authHeaders(userToken, "revrace-dep-" + i)),
                        TransactionResponse.class
                );
                assertThat(dep.getStatusCode()).isEqualTo(HttpStatus.CREATED);

                ResponseEntity<TransactionResponse> tx = restTemplate.postForEntity(
                        "/api/v1/transfers",
                        new HttpEntity<>("{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"amount\":100.00}"
                                .formatted(alice, bob), authHeaders(userToken, "revrace-tx-" + i)),
                        TransactionResponse.class
                );
                assertThat(tx.getStatusCode()).isEqualTo(HttpStatus.CREATED);

                aliceIds.add(alice);
                bobIds.add(bob);
                charlieIds.add(charlie);
                transferTxIds.add(tx.getBody().id());
                allWallets.addAll(List.of(alice, bob, charlie));
            }

            ConcurrentLinkedQueue<String> unexpectedResponses = new ConcurrentLinkedQueue<>();

            // 20 threads = 10 reversal threads + 10 competing spend threads starting together
            runConcurrently(pairCount * 2, 60, threadIdx -> {
                int pairIdx = threadIdx / 2;
                boolean isReversal = (threadIdx % 2 == 0);
                if (isReversal) {
                    ResponseEntity<String> resp = restTemplate.postForEntity(
                            "/api/v1/transactions/" + transferTxIds.get(pairIdx) + "/reverse",
                            new HttpEntity<>("{\"reason\":\"Compete reverse\"}", authHeaders(adminToken, "revrace-rev-" + pairIdx)),
                            String.class
                    );
                    if (resp.getStatusCode() != HttpStatus.CREATED && resp.getStatusCode() != HttpStatus.CONFLICT) {
                        unexpectedResponses.add("rev-" + pairIdx + ":" + resp.getStatusCode() + "/" + resp.getBody());
                    }
                } else {
                    ResponseEntity<String> resp = restTemplate.postForEntity(
                            "/api/v1/transfers",
                            new HttpEntity<>("{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"amount\":100.00}"
                                    .formatted(bobIds.get(pairIdx), charlieIds.get(pairIdx)),
                                    authHeaders(userToken, "revrace-spend-" + pairIdx)),
                            String.class
                    );
                    if (resp.getStatusCode() != HttpStatus.CREATED && resp.getStatusCode() != HttpStatus.UNPROCESSABLE_ENTITY) {
                        unexpectedResponses.add("spend-" + pairIdx + ":" + resp.getStatusCode() + "/" + resp.getBody());
                    }
                }
            });

            assertThat(unexpectedResponses).isEmpty();
            for (int i = 0; i < pairCount; i++) {
                BigDecimal aliceBal = accountRepository.findById(aliceIds.get(i)).orElseThrow().getCachedBalance();
                BigDecimal bobBal = accountRepository.findById(bobIds.get(i)).orElseThrow().getCachedBalance();
                BigDecimal charlieBal = accountRepository.findById(charlieIds.get(i)).orElseThrow().getCachedBalance();

                assertThat(aliceBal).isGreaterThanOrEqualTo(BigDecimal.ZERO);
                assertThat(bobBal).isGreaterThanOrEqualTo(BigDecimal.ZERO);
                assertThat(charlieBal).isGreaterThanOrEqualTo(BigDecimal.ZERO);
                assertThat(aliceBal.add(bobBal).add(charlieBal)).isEqualByComparingTo("100.0000");
                // Mutually exclusive valid terminal outcomes
                boolean reversedFirst = aliceBal.compareTo(new BigDecimal("100.00")) == 0
                        && bobBal.compareTo(BigDecimal.ZERO) == 0
                        && charlieBal.compareTo(BigDecimal.ZERO) == 0;
                boolean spentFirst = aliceBal.compareTo(BigDecimal.ZERO) == 0
                        && bobBal.compareTo(BigDecimal.ZERO) == 0
                        && charlieBal.compareTo(new BigDecimal("100.00")) == 0;
                assertThat(reversedFirst || spentFirst).isTrue();
            }

            assertWalletAndReconciliationInvariants(allWallets, new BigDecimal("1000.0000"));
        });
    }

    @Test
    void mixedChaosTransfersReversalsAndReconciliationReportNoFalseDrift() throws Exception {
        runIterations(() -> {
            LedgerUserPrincipal admin = adminPrincipal();
            int accountCount = 6;
            List<UUID> walletIds = new ArrayList<>(accountCount);
            BigDecimal initialEach = new BigDecimal("500.0000");

            for (int i = 0; i < accountCount; i++) {
                UUID id = createWalletViaService(admin, "Chaos-" + i, "USD");
                ledgerService.deposit(new DepositRequest(id, initialEach, "Seed", "CH-SEED-" + i), "ch-seed-" + i, admin);
                walletIds.add(id);
            }

            // Pre-create 10 transfers to serve as contention targets for concurrent reversals
            List<UUID> reversibleTransferIds = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                UUID from = walletIds.get(i % accountCount);
                UUID to = walletIds.get((i + 1) % accountCount);
                TransactionResponse tx = ledgerService.transfer(
                        new TransferRequest(from, to, new BigDecimal("10.00"), "Seed tx " + i, "CH-PRE-" + i),
                        "ch-pre-" + i,
                        admin
                );
                reversibleTransferIds.add(tx.id());
            }

            CopyOnWriteArrayList<ReconciliationReportResponse> liveReports = new CopyOnWriteArrayList<>();
            int transferThreads = 30;
            int reversalThreads = 10;
            int reconThreads = 5;
            int totalThreads = transferThreads + reversalThreads + reconThreads;

            runConcurrently(totalThreads, 90, threadIdx -> {
                if (threadIdx < transferThreads) {
                    ThreadLocalRandom random = ThreadLocalRandom.current();
                    for (int op = 0; op < 4; op++) {
                        int fromIdx = random.nextInt(accountCount);
                        int toIdx = (fromIdx + 1 + random.nextInt(accountCount - 1)) % accountCount;
                        try {
                            ledgerService.transfer(
                                    new TransferRequest(
                                            walletIds.get(fromIdx),
                                            walletIds.get(toIdx),
                                            BigDecimal.valueOf(random.nextInt(1, 15)),
                                            "Mixed chaos transfer",
                                            "MX-" + threadIdx + "-" + op
                                    ),
                                    "mx-tx-" + threadIdx + "-" + op,
                                    admin
                            );
                        } catch (InsufficientFundsException expected) {
                            // Acceptable under random transfers
                        }
                    }
                } else if (threadIdx < transferThreads + reversalThreads) {
                    int revIdx = threadIdx - transferThreads;
                    UUID targetTx = reversibleTransferIds.get(revIdx % reversibleTransferIds.size());
                    try {
                        ledgerService.reverseTransaction(
                                targetTx,
                                new ReverseTransactionRequest("Chaos reversal " + revIdx),
                                "mx-rev-" + revIdx,
                                admin
                        );
                    } catch (TransactionAlreadyReversedException | ReversalBalanceViolationException expected) {
                        // Expected under concurrent reversal or emptied destination
                    }
                } else {
                    liveReports.add(reconciliationService.runReconciliation("chaos-runner"));
                }
            });

            assertThat(liveReports).hasSize(reconThreads);
            for (ReconciliationReportResponse report : liveReports) {
                assertThat(report.status()).isEqualTo(ReconciliationStatus.OK);
                assertThat(report.mismatchedAccounts()).isZero();
                assertThat(report.totalDiscrepancyCount()).isZero();
                assertThat(report.unbalancedTransactions()).isZero();
                assertThat(report.globalBalanced()).isTrue();
            }

            assertWalletAndReconciliationInvariants(
                    walletIds, initialEach.multiply(BigDecimal.valueOf(accountCount))
            );
        });
    }

    @Test
    void firstEverDepositInBrandNewCurrency50ThreadsRaceCleanly() throws Exception {
        runIterations(() -> {
            String token = registerAndLogin("jpy.race@ledgerlock.dev", "JPY Race User", "StrongPass#2026");
            UUID walletId = createWalletViaHttp(token, "JPY Race Wallet", "JPY");

            // Assert no JPY settlement account exists prior to the concurrent first-ever deposits
            assertThat(accountRepository.findFirstByTypeAndCurrencyAndAllowOverdraftTrue(AccountType.ASSET, "JPY"))
                    .isEmpty();

            int threads = 50;
            AtomicInteger createdCount = new AtomicInteger();
            ConcurrentLinkedQueue<String> unexpectedResponses = new ConcurrentLinkedQueue<>();

            runConcurrently(threads, 60, threadIdx -> {
                ResponseEntity<String> resp = restTemplate.postForEntity(
                        "/api/v1/deposits",
                        new HttpEntity<>(
                                "{\"accountId\":\"%s\",\"amount\":100.00,\"description\":\"First JPY deposit %d\"}"
                                        .formatted(walletId, threadIdx),
                                authHeaders(token, "jpy-first-" + threadIdx)
                        ),
                        String.class
                );
                if (resp.getStatusCode() == HttpStatus.CREATED) {
                    createdCount.incrementAndGet();
                } else {
                    unexpectedResponses.add(resp.getStatusCode() + "/" + resp.getBody());
                }
            });

            assertThat(unexpectedResponses).isEmpty();
            assertThat(createdCount.get()).isEqualTo(threads);

            Integer settlementCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM accounts WHERE type = 'ASSET' AND currency = 'JPY' AND allow_overdraft = TRUE",
                    Integer.class
            );
            assertThat(settlementCount).isEqualTo(1);
            assertWalletAndReconciliationInvariants(List.of(walletId), new BigDecimal("5000.0000"));
        });
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    @FunctionalInterface
    private interface ThrowingIntConsumer {
        void accept(int index) throws Exception;
    }

    private void runIterations(ThrowingRunnable scenario) throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            if (i > 0) {
                cleanDatabaseAndRedis();
            }
            scenario.run();
        }
    }

    private void runConcurrently(int threadCount, long timeoutSeconds, ThrowingIntConsumer worker) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();
        List<Future<?>> futures = new ArrayList<>(threadCount);

        try {
            for (int i = 0; i < threadCount; i++) {
                final int index = i;
                futures.add(executor.submit(() -> {
                    readyLatch.countDown();
                    try {
                        if (!startLatch.await(timeoutSeconds, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Start latch timed out for worker " + index);
                        }
                        worker.accept(index);
                    } catch (Throwable t) {
                        failures.add(t);
                    }
                }));
            }

            assertThat(readyLatch.await(timeoutSeconds, TimeUnit.SECONDS))
                    .as("All %d worker threads should reach start gate", threadCount)
                    .isTrue();
            startLatch.countDown();

            for (Future<?> future : futures) {
                future.get(timeoutSeconds, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }

        assertThat(failures)
                .as("Unexpected thread exceptions during concurrent run: %s", failures)
                .isEmpty();
    }

    private void assertWalletAndReconciliationInvariants(List<UUID> walletIds, BigDecimal expectedWalletSum) {
        BigDecimal actualSum = BigDecimal.ZERO;
        for (UUID walletId : walletIds) {
            Account account = accountRepository.findById(walletId).orElseThrow();
            BigDecimal computed = ledgerEntryRepository.computeBalanceByAccountId(walletId);
            assertThat(account.getCachedBalance()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
            assertThat(account.getCachedBalance()).isEqualByComparingTo(computed);
            actualSum = actualSum.add(account.getCachedBalance());
        }
        assertThat(actualSum).isEqualByComparingTo(expectedWalletSum);

        BigDecimal globalNet = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(CASE WHEN direction = 'DEBIT' THEN amount ELSE -amount END), 0) FROM ledger_entries",
                BigDecimal.class
        );
        assertThat(globalNet).isEqualByComparingTo(BigDecimal.ZERO);

        ReconciliationReportResponse report = reconciliationService.runReconciliation("suite-verify");
        assertThat(report.status()).isEqualTo(ReconciliationStatus.OK);
        assertThat(report.mismatchedAccounts()).isZero();
        assertThat(report.unbalancedTransactions()).isZero();
        assertThat(report.globalBalanced()).isTrue();
    }

    private LedgerUserPrincipal adminPrincipal() {
        User admin = userRepository.findByEmailIgnoreCase("admin.conc@ledgerlock.dev").orElseThrow();
        return new LedgerUserPrincipal(admin.getId(), admin.getEmail(), "", true, Set.of(UserRole.ADMIN));
    }

    private UUID createWalletViaService(LedgerUserPrincipal admin, String name, String currency) {
        return accountService.createAccount(
                new CreateAccountRequest(name, AccountType.CUSTOMER_WALLET, currency, false, admin.getUserId()),
                admin
        ).id();
    }

    private String registerAndLogin(String email, String fullName, String password) {
        HttpHeaders json = new HttpHeaders();
        json.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> reg = restTemplate.postForEntity(
                "/api/v1/auth/register",
                new HttpEntity<>("{\"email\":\"%s\",\"fullName\":\"%s\",\"password\":\"%s\"}"
                        .formatted(email, fullName, password), json),
                String.class
        );
        assertThat(reg.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        return login(email, password);
    }

    private String login(String email, String password) {
        HttpHeaders json = new HttpHeaders();
        json.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<AuthResponse> resp = restTemplate.postForEntity(
                "/api/v1/auth/login",
                new HttpEntity<>("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password), json),
                AuthResponse.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        return resp.getBody().accessToken();
    }

    private UUID createWalletViaHttp(String token, String name, String currency) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        ResponseEntity<com.ledgerlock.dto.response.AccountResponse> resp = restTemplate.postForEntity(
                "/api/v1/accounts",
                new HttpEntity<>("{\"name\":\"%s\",\"type\":\"CUSTOMER_WALLET\",\"currency\":\"%s\"}"
                        .formatted(name, currency), headers),
                com.ledgerlock.dto.response.AccountResponse.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return resp.getBody().id();
    }

    private HttpHeaders authHeaders(String token, String idempotencyKey) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        headers.set("Idempotency-Key", idempotencyKey);
        return headers;
    }
}
