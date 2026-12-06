package com.ledgerlock.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.domain.enums.AccountType;
import com.ledgerlock.domain.enums.ReconciliationStatus;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.dto.request.CreateAccountRequest;
import com.ledgerlock.dto.request.DepositRequest;
import com.ledgerlock.dto.request.TransferRequest;
import com.ledgerlock.dto.response.ReconciliationReportResponse;
import com.ledgerlock.dto.response.TransactionResponse;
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
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ledgerlock.admin.seed.email=admin.phase5@ledgerlock.dev",
        "ledgerlock.admin.seed.password=AdminSecret123!",
        "ledgerlock.admin.seed.full-name=Phase5 Admin",
        "spring.datasource.hikari.connection-timeout=15000",
        "ledgerlock.rate-limit.login-per-ip-per-minute=200",
        "ledgerlock.rate-limit.login-per-email-per-minute=200",
        "ledgerlock.rate-limit.api-per-ip-per-minute=1000"
})
class ReconciliationAndObservabilityIT extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccountService accountService;

    @Autowired
    private LedgerService ledgerService;

    @Autowired
    private ReconciliationService reconciliationService;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void cleanLedgerReconciliationReportsOkAndUpdatesMetricsAndAudit() throws Exception {
        String aliceToken = registerAndGetToken("recon.ok.alice@ledgerlock.dev", "Recon Alice");
        String bobToken = registerAndGetToken("recon.ok.bob@ledgerlock.dev", "Recon Bob");
        String adminToken = loginAndGetToken("admin.phase5@ledgerlock.dev", "AdminSecret123!");

        UUID aliceWallet = createWallet(aliceToken, "Alice Recon USD");
        UUID bobWallet = createWallet(bobToken, "Bob Recon USD");

        deposit(aliceToken, aliceWallet, "200.00", "recon-ok-dep");
        transfer(aliceToken, aliceWallet, bobWallet, "50.00", "recon-ok-tr");

        ResponseEntity<ReconciliationReportResponse> runResp = restTemplate.postForEntity(
                "/api/v1/admin/reconciliation/run",
                new HttpEntity<>(authJsonHeaders(adminToken)),
                ReconciliationReportResponse.class
        );
        assertThat(runResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        ReconciliationReportResponse report = runResp.getBody();
        assertThat(report.status()).isEqualTo(ReconciliationStatus.OK);
        assertThat(report.mismatchedAccounts()).isZero();
        assertThat(report.unbalancedTransactions()).isZero();
        assertThat(report.globalBalanced()).isTrue();
        assertThat(report.totalDebits()).isEqualByComparingTo(report.totalCredits());
        assertThat(report.currencyTotals().get("USD")).isEqualByComparingTo("0.0000");

        // Latest & paginated report endpoints return the same report
        ResponseEntity<ReconciliationReportResponse> latestResp = restTemplate.exchange(
                "/api/v1/admin/reconciliation/report",
                HttpMethod.GET,
                new HttpEntity<>(authJsonHeaders(adminToken)),
                ReconciliationReportResponse.class
        );
        assertThat(latestResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(latestResp.getBody().id()).isEqualTo(report.id());

        ResponseEntity<String> listResp = restTemplate.exchange(
                "/api/v1/admin/reconciliation/reports?page=0&size=10",
                HttpMethod.GET,
                new HttpEntity<>(authJsonHeaders(adminToken)),
                String.class
        );
        assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(listResp.getBody()).get("totalElements").asLong()).isGreaterThanOrEqualTo(1L);

        // Micrometer metrics exposed via Actuator
        ResponseEntity<String> transfersMetric = restTemplate.exchange(
                "/actuator/metrics/transfers_total",
                HttpMethod.GET,
                new HttpEntity<>(authJsonHeaders(adminToken)),
                String.class
        );
        assertThat(transfersMetric.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(transfersMetric.getBody())
                .get("measurements").get(0).get("value").asDouble()).isGreaterThanOrEqualTo(1.0);

        ResponseEntity<String> driftGauge = restTemplate.exchange(
                "/actuator/metrics/reconciliation_last_drift_count",
                HttpMethod.GET,
                new HttpEntity<>(authJsonHeaders(adminToken)),
                String.class
        );
        assertThat(driftGauge.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(driftGauge.getBody())
                .get("measurements").get(0).get("value").asDouble()).isEqualTo(0.0);

        ResponseEntity<String> tsGauge = restTemplate.exchange(
                "/actuator/metrics/reconciliation_last_run_timestamp",
                HttpMethod.GET,
                new HttpEntity<>(authJsonHeaders(adminToken)),
                String.class
        );
        assertThat(tsGauge.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(tsGauge.getBody())
                .get("measurements").get(0).get("value").asDouble()).isGreaterThan(0.0);
    }

    @Test
    void tamperedCachedBalanceDetectedWithoutAutoFixing() throws Exception {
        String aliceToken = registerAndGetToken("recon.tamper@ledgerlock.dev", "Tamper Alice");
        String adminToken = loginAndGetToken("admin.phase5@ledgerlock.dev", "AdminSecret123!");
        UUID walletId = createWallet(aliceToken, "Tamper Wallet");

        deposit(aliceToken, walletId, "100.00", "tamper-dep-1");

        try {
            // Direct SQL tamper on cached_balance
            jdbcTemplate.update("UPDATE accounts SET cached_balance = cached_balance + 42.5000 WHERE id = ?", walletId);

            ResponseEntity<ReconciliationReportResponse> runResp = restTemplate.postForEntity(
                    "/api/v1/admin/reconciliation/run",
                    new HttpEntity<>(authJsonHeaders(adminToken)),
                    ReconciliationReportResponse.class
            );
            assertThat(runResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            ReconciliationReportResponse report = runResp.getBody();
            assertThat(report.status()).isEqualTo(ReconciliationStatus.DRIFT_DETECTED);
            assertThat(report.mismatchedAccounts()).isEqualTo(1);
            assertThat(report.discrepancies()).hasSize(1);
            assertThat(report.discrepancies().getFirst().accountId()).isEqualTo(walletId);
            assertThat(report.discrepancies().getFirst().cachedBalance()).isEqualByComparingTo("142.5000");
            assertThat(report.discrepancies().getFirst().computedBalance()).isEqualByComparingTo("100.0000");
            assertThat(report.discrepancies().getFirst().difference()).isEqualByComparingTo("42.5000");

            // Balance must NOT be auto-fixed
            BigDecimal cachedAfter = jdbcTemplate.queryForObject(
                    "SELECT cached_balance FROM accounts WHERE id = ?", BigDecimal.class, walletId
            );
            assertThat(cachedAfter).isEqualByComparingTo("142.5000");
        } finally {
            // Restore clean state so concurrent/later tests in the same class see a balanced ledger
            jdbcTemplate.update("UPDATE accounts SET cached_balance = 100.0000 WHERE id = ?", walletId);
        }
    }

    @Test
    void appendOnlyTriggersRejectUpdateAndDeleteOnLedgerEntriesAndAuditLog() throws Exception {
        String aliceToken = registerAndGetToken("trigger.alice@ledgerlock.dev", "Trigger Alice");
        UUID walletId = createWallet(aliceToken, "Trigger Wallet");
        TransactionResponse tx = deposit(aliceToken, walletId, "50.00", "trigger-dep").getBody();

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE ledger_entries SET amount = 999.0000 WHERE transaction_id = ?", tx.id()
        )).hasMessageContaining("append-only");

        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM ledger_entries WHERE transaction_id = ?", tx.id()
        )).hasMessageContaining("append-only");

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE audit_log SET action = 'TAMPERED' WHERE entity_id = ?", tx.id().toString()
        )).hasMessageContaining("append-only");

        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM audit_log WHERE entity_id = ?", tx.id().toString()
        )).hasMessageContaining("append-only");
    }

    @Test
    void reconciliationDuringConcurrentTransfersReportsNoFalseDrift() throws Exception {
        var admin = userRepository.findByEmailIgnoreCase("admin.phase5@ledgerlock.dev").orElseThrow();
        LedgerUserPrincipal adminPrincipal = new LedgerUserPrincipal(
                admin.getId(), admin.getEmail(), "", true, Set.of(UserRole.ADMIN)
        );

        int accountCount = 4;
        List<UUID> accountIds = new ArrayList<>();
        for (int i = 0; i < accountCount; i++) {
            UUID accountId = accountService.createAccount(
                    new CreateAccountRequest("Snapshot-" + i, AccountType.CUSTOMER_WALLET, "USD", false, admin.getId()),
                    adminPrincipal
            ).id();
            ledgerService.deposit(
                    new DepositRequest(accountId, new BigDecimal("5000.00"), "Seed", "SNAP-" + i),
                    "snap-seed-" + UUID.randomUUID(),
                    adminPrincipal
            );
            accountIds.add(accountId);
        }

        int writerThreads = 20;
        int transfersPerThread = 10;
        ExecutorService executor = Executors.newFixedThreadPool(writerThreads + 1);
        CountDownLatch ready = new CountDownLatch(writerThreads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicBoolean writersDone = new AtomicBoolean(false);
        List<Future<?>> writerFutures = new ArrayList<>();

        for (int t = 0; t < writerThreads; t++) {
            final int threadIdx = t;
            writerFutures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                ThreadLocalRandom random = ThreadLocalRandom.current();
                for (int op = 0; op < transfersPerThread; op++) {
                    int fromIdx = random.nextInt(accountCount);
                    int toIdx = (fromIdx + 1 + random.nextInt(accountCount - 1)) % accountCount;
                    BigDecimal amount = BigDecimal.valueOf(random.nextInt(1, 25));
                    ledgerService.transfer(
                            new TransferRequest(accountIds.get(fromIdx), accountIds.get(toIdx), amount, "Snap", null),
                            "snap-tr-" + threadIdx + "-" + op + "-" + UUID.randomUUID(),
                            adminPrincipal
                    );
                }
                return null;
            }));
        }

        ready.await();
        start.countDown();

        List<ReconciliationReportResponse> concurrentReports = new ArrayList<>();
        Future<?> reconFuture = executor.submit(() -> {
            while (!writersDone.get()) {
                concurrentReports.add(reconciliationService.runReconciliation("CONCURRENT_TEST"));
            }
            return null;
        });

        for (Future<?> f : writerFutures) {
            f.get();
        }
        writersDone.set(true);
        reconFuture.get();
        executor.shutdown();

        assertThat(concurrentReports).isNotEmpty();
        assertThat(concurrentReports).allSatisfy(report -> {
            assertThat(report.status()).isEqualTo(ReconciliationStatus.OK);
            assertThat(report.mismatchedAccounts()).isZero();
            assertThat(report.unbalancedTransactions()).isZero();
            assertThat(report.globalBalanced()).isTrue();
        });
    }

    @Test
    void nonAdminCustomerGets403OnAllAdminEndpoints() throws Exception {
        String customerToken = registerAndGetToken("nonadmin.phase5@ledgerlock.dev", "NonAdmin");
        HttpHeaders headers = authJsonHeaders(customerToken);

        assertThat(restTemplate.postForEntity("/api/v1/admin/reconciliation/run", new HttpEntity<>(headers), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(restTemplate.exchange("/api/v1/admin/reconciliation/report", HttpMethod.GET,
                new HttpEntity<>(headers), String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(restTemplate.exchange("/api/v1/admin/reconciliation/reports", HttpMethod.GET,
                new HttpEntity<>(headers), String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(restTemplate.exchange("/api/v1/admin/audit", HttpMethod.GET,
                new HttpEntity<>(headers), String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void requestIdEchoedValidatedGeneratedAndPropagatedToTransactionsAuditAndErrors() throws Exception {
        String aliceToken = registerAndGetToken("reqid.alice@ledgerlock.dev", "ReqId Alice");
        String adminToken = loginAndGetToken("admin.phase5@ledgerlock.dev", "AdminSecret123!");
        UUID walletId = createWallet(aliceToken, "ReqId Wallet");

        // 1. Valid custom X-Request-ID is echoed and persisted on transaction & audit_log
        String customReqId = "client-trace-12345";
        HttpHeaders headers = authJsonHeaders(aliceToken);
        headers.set("Idempotency-Key", "reqid-dep-1");
        headers.set("X-Request-ID", customReqId);
        ResponseEntity<TransactionResponse> depResp = restTemplate.postForEntity(
                "/api/v1/deposits",
                new HttpEntity<>("{\"accountId\":\"%s\",\"amount\":25.00}".formatted(walletId), headers),
                TransactionResponse.class
        );
        assertThat(depResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(depResp.getHeaders().getFirst("X-Request-ID")).isEqualTo(customReqId);
        assertThat(depResp.getBody().requestId()).isEqualTo(customReqId);

        ResponseEntity<String> auditResp = restTemplate.exchange(
                "/api/v1/admin/audit?requestId=" + customReqId,
                HttpMethod.GET,
                new HttpEntity<>(authJsonHeaders(adminToken)),
                String.class
        );
        assertThat(auditResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode auditJson = objectMapper.readTree(auditResp.getBody());
        assertThat(auditJson.get("totalElements").asLong()).isGreaterThanOrEqualTo(1L);
        assertThat(auditJson.get("content").get(0).get("requestId").asText()).isEqualTo(customReqId);

        // 2. Invalid X-Request-ID is replaced and matched in ProblemDetail.requestId
        HttpHeaders badReqIdHeaders = authJsonHeaders(aliceToken);
        badReqIdHeaders.set("X-Request-ID", "bad$id!");
        ResponseEntity<String> errorResp = restTemplate.postForEntity(
                "/api/v1/transfers",
                new HttpEntity<>("{}", badReqIdHeaders),
                String.class
        );
        String echoedGenerated = errorResp.getHeaders().getFirst("X-Request-ID");
        assertThat(echoedGenerated).isNotNull().isNotEqualTo("bad$id!");
        assertThat(UUID.fromString(echoedGenerated)).isNotNull();
        assertThat(objectMapper.readTree(errorResp.getBody()).get("requestId").asText()).isEqualTo(echoedGenerated);

        // 3. Missing X-Request-ID receives a generated UUID
        ResponseEntity<String> noHeaderResp = restTemplate.exchange(
                "/api/v1/accounts",
                HttpMethod.GET,
                new HttpEntity<>(authJsonHeaders(aliceToken)),
                String.class
        );
        String generated = noHeaderResp.getHeaders().getFirst("X-Request-ID");
        assertThat(UUID.fromString(generated)).isNotNull();
    }

    @Test
    void failedLoginWritesAuditRowWithoutPasswordAndAuditEndpointCapsPageSize() throws Exception {
        String email = "auditlogin.alice@ledgerlock.dev";
        registerAndGetToken(email, "Audit Login Alice");
        String adminToken = loginAndGetToken("admin.phase5@ledgerlock.dev", "AdminSecret123!");

        String secretWrongPassword = "DoNotLogThisPassword999!";
        HttpHeaders loginHeaders = new HttpHeaders();
        loginHeaders.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> failedLogin = restTemplate.postForEntity(
                "/api/v1/auth/login",
                new HttpEntity<>("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, secretWrongPassword), loginHeaders),
                String.class
        );
        assertThat(failedLogin.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        ResponseEntity<String> auditResp = restTemplate.exchange(
                "/api/v1/admin/audit?entity=USER&entityId=" + email + "&size=500",
                HttpMethod.GET,
                new HttpEntity<>(authJsonHeaders(adminToken)),
                String.class
        );
        assertThat(auditResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = objectMapper.readTree(auditResp.getBody());
        assertThat(json.get("size").asInt()).isEqualTo(100);
        assertThat(json.get("content").size()).isGreaterThanOrEqualTo(1);
        JsonNode row = json.get("content").get(0);
        assertThat(row.get("action").asText()).isEqualTo("LOGIN_FAILED");
        assertThat(row.get("payload").get("email").asText()).isEqualTo(email);
        assertThat(auditResp.getBody()).doesNotContain(secretWrongPassword);
    }

    @Test
    void driftDetectedByRawSqlUnbalancedTransactionsOnly() {
        UUID adminId = userRepository.findByEmailIgnoreCase("admin.phase5@ledgerlock.dev").orElseThrow().getId();
        UUID settlementId = UUID.randomUUID();
        UUID walletId = UUID.randomUUID();
        UUID txDebitOnly = UUID.randomUUID();
        UUID txCreditOnly = UUID.randomUUID();

        // Disable trigger inside this test transaction only, commit unbalanced legs where
        // cached == computed == latestAfter and per-currency/global sums remain 0, then re-enable trigger.
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.execute("ALTER TABLE ledger_entries DISABLE TRIGGER trg_verify_transaction_balanced");
            try {
                jdbcTemplate.update("""
                        INSERT INTO accounts (id, owner_id, name, type, currency, cached_balance, allow_overdraft, status, version)
                        VALUES (?, ?, 'SQL Settlement', 'ASSET', 'USD', -50.0000, TRUE, 'ACTIVE', 0),
                               (?, ?, 'SQL Wallet', 'CUSTOMER_WALLET', 'USD', 50.0000, FALSE, 'ACTIVE', 0)
                        """, settlementId, adminId, walletId, adminId);

                jdbcTemplate.update("""
                        INSERT INTO transactions (id, initiated_by, idempotency_key, request_hash, type, status, request_id)
                        VALUES (?, ?, ?, 'h1', 'DEPOSIT', 'POSTED', 'req-sql-1'),
                               (?, ?, ?, 'h2', 'DEPOSIT', 'POSTED', 'req-sql-2')
                        """, txDebitOnly, adminId, "sql-unbal-1-" + txDebitOnly,
                        txCreditOnly, adminId, "sql-unbal-2-" + txCreditOnly);

                jdbcTemplate.update("""
                        INSERT INTO ledger_entries (transaction_id, account_id, direction, amount, balance_after)
                        VALUES (?, ?, 'DEBIT', 50.0000, -50.0000),
                               (?, ?, 'CREDIT', 50.0000, 50.0000)
                        """, txDebitOnly, settlementId, txCreditOnly, walletId);
            } finally {
                jdbcTemplate.execute("ALTER TABLE ledger_entries ENABLE TRIGGER trg_verify_transaction_balanced");
            }
        });

        ReconciliationReportResponse report = reconciliationService.runReconciliation("admin.phase5@ledgerlock.dev");
        assertThat(report.status()).isEqualTo(ReconciliationStatus.DRIFT_DETECTED);
        assertThat(report.mismatchedAccounts()).isZero();
        assertThat(report.unbalancedTransactions()).isEqualTo(2);
        assertThat(report.globalBalanced()).isTrue();
        assertThat(report.currencyTotals().get("USD")).isEqualByComparingTo("0.0000");
    }

    @Test
    void driftDetectedByRawSqlGlobalDebitCreditMismatchWithMatchingAccountBalances() {
        UUID adminId = userRepository.findByEmailIgnoreCase("admin.phase5@ledgerlock.dev").orElseThrow().getId();
        UUID walletId = UUID.randomUUID();
        UUID badTxId = UUID.randomUUID();

        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.execute("ALTER TABLE ledger_entries DISABLE TRIGGER trg_verify_transaction_balanced");
            try {
                jdbcTemplate.update("""
                        INSERT INTO accounts (id, owner_id, name, type, currency, cached_balance, allow_overdraft, status, version)
                        VALUES (?, ?, 'SQL Global Mismatch Wallet', 'CUSTOMER_WALLET', 'USD', 75.0000, FALSE, 'ACTIVE', 0)
                        """, walletId, adminId);

                jdbcTemplate.update("""
                        INSERT INTO transactions (id, initiated_by, idempotency_key, request_hash, type, status, request_id)
                        VALUES (?, ?, ?, 'h-gm', 'DEPOSIT', 'POSTED', 'req-sql-gm')
                        """, badTxId, adminId, "sql-gm-" + badTxId);

                jdbcTemplate.update("""
                        INSERT INTO ledger_entries (transaction_id, account_id, direction, amount, balance_after)
                        VALUES (?, ?, 'CREDIT', 75.0000, 75.0000)
                        """, badTxId, walletId);
            } finally {
                jdbcTemplate.execute("ALTER TABLE ledger_entries ENABLE TRIGGER trg_verify_transaction_balanced");
            }
        });

        ReconciliationReportResponse report = reconciliationService.runReconciliation("admin.phase5@ledgerlock.dev");
        assertThat(report.status()).isEqualTo(ReconciliationStatus.DRIFT_DETECTED);
        assertThat(report.mismatchedAccounts()).isZero();
        assertThat(report.globalBalanced()).isFalse();
        assertThat(report.totalDebits()).isEqualByComparingTo("0.0000");
        assertThat(report.totalCredits()).isEqualByComparingTo("75.0000");
    }

    @Test
    void driftDetectedByNonZeroPerCurrencySumOnly() {
        UUID adminId = userRepository.findByEmailIgnoreCase("admin.phase5@ledgerlock.dev").orElseThrow().getId();
        UUID eurSettlementId = UUID.randomUUID();
        UUID usdWalletId = UUID.randomUUID();
        UUID crossCcyTxId = UUID.randomUUID();

        // Single balanced double-entry tx (DEBIT 40 EUR == CREDIT 40 USD):
        // triggers stay satisfied, global debits == credits, cached == computed == latestAfter,
        // zero unbalanced transactions — ONLY per-currency totals are non-zero.
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                    INSERT INTO accounts (id, owner_id, name, type, currency, cached_balance, allow_overdraft, status, version)
                    VALUES (?, ?, 'SQL EUR Settlement', 'ASSET', 'EUR', -40.0000, TRUE, 'ACTIVE', 0),
                           (?, ?, 'SQL USD Wallet', 'CUSTOMER_WALLET', 'USD', 40.0000, FALSE, 'ACTIVE', 0)
                    """, eurSettlementId, adminId, usdWalletId, adminId);

            jdbcTemplate.update("""
                    INSERT INTO transactions (id, initiated_by, idempotency_key, request_hash, type, status, request_id)
                    VALUES (?, ?, ?, 'h-ccy', 'TRANSFER', 'POSTED', 'req-sql-ccy')
                    """, crossCcyTxId, adminId, "sql-ccy-" + crossCcyTxId);

            jdbcTemplate.update("""
                    INSERT INTO ledger_entries (transaction_id, account_id, direction, amount, balance_after)
                    VALUES (?, ?, 'DEBIT', 40.0000, -40.0000),
                           (?, ?, 'CREDIT', 40.0000, 40.0000)
                    """, crossCcyTxId, eurSettlementId, crossCcyTxId, usdWalletId);
        });

        ReconciliationReportResponse report = reconciliationService.runReconciliation("admin.phase5@ledgerlock.dev");
        assertThat(report.status()).isEqualTo(ReconciliationStatus.DRIFT_DETECTED);
        assertThat(report.mismatchedAccounts()).isZero();
        assertThat(report.unbalancedTransactions()).isZero();
        assertThat(report.globalBalanced()).isTrue();
        assertThat(report.currencyTotals().get("USD")).isEqualByComparingTo("40.0000");
        assertThat(report.currencyTotals().get("EUR")).isEqualByComparingTo("-40.0000");
    }

    private ResponseEntity<TransactionResponse> deposit(
            String token, UUID accountId, String amount, String idempotencyKey
    ) {
        HttpHeaders headers = authJsonHeaders(token);
        headers.set("Idempotency-Key", idempotencyKey);
        return restTemplate.postForEntity(
                "/api/v1/deposits",
                new HttpEntity<>("{\"accountId\":\"%s\",\"amount\":%s}".formatted(accountId, amount), headers),
                TransactionResponse.class
        );
    }

    private ResponseEntity<TransactionResponse> transfer(
            String token, UUID fromId, UUID toId, String amount, String idempotencyKey
    ) {
        HttpHeaders headers = authJsonHeaders(token);
        headers.set("Idempotency-Key", idempotencyKey);
        return restTemplate.postForEntity(
                "/api/v1/transfers",
                new HttpEntity<>("{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"amount\":%s}"
                        .formatted(fromId, toId, amount), headers),
                TransactionResponse.class
        );
    }

    private UUID createWallet(String token, String name) throws Exception {
        ResponseEntity<String> resp = restTemplate.postForEntity(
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
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return UUID.fromString(objectMapper.readTree(resp.getBody()).get("id").asText());
    }

    private String registerAndGetToken(String email, String fullName) throws Exception {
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
        return loginAndGetToken(email, "Password123!");
    }

    private String loginAndGetToken(String email, String password) throws Exception {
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
        return objectMapper.readTree(resp.getBody()).get("accessToken").asText();
    }

    private HttpHeaders authJsonHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        return headers;
    }
}
