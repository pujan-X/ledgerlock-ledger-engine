package com.ledgerlock.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerlock.service.SettlementAccountService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ledgerlock.admin.seed.email=admin@ledgerlock.dev",
        "ledgerlock.admin.seed.password=AdminSecret123!",
        "ledgerlock.admin.seed.full-name=Root Admin",
        "ledgerlock.rate-limit.login-per-ip-per-minute=100",
        "ledgerlock.rate-limit.api-per-ip-per-minute=500"
})
class LedgerIntegrationTest {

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
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void depositTransferWithdrawMaintainExactCachedAndComputedBalances() throws Exception {
        String aliceToken = registerAndGetToken("alice.ledger@ledgerlock.dev", "Alice");
        String bobToken = registerAndGetToken("bob.ledger@ledgerlock.dev", "Bob");
        String adminToken = loginAndGetToken("admin@ledgerlock.dev", "AdminSecret123!");

        UUID aliceUsd = createWallet(aliceToken, "Alice USD", "USD");
        UUID bobUsd = createWallet(bobToken, "Bob USD", "USD");
        UUID bobEur = createWallet(bobToken, "Bob EUR", "EUR");

        // 1. Deposit $250.00 into Alice's wallet
        MvcResult depResult = mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "dep-alice-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "accountId": "%s",
                                  "amount": 250.00,
                                  "description": "Initial funding",
                                  "reference": "ACH-100"
                                }
                                """.formatted(aliceUsd)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("DEPOSIT"))
                .andExpect(jsonPath("$.status").value("POSTED"))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andReturn();

        UUID depositTxId = UUID.fromString(
                objectMapper.readTree(depResult.getResponse().getContentAsString()).get("id").asText()
        );
        assertBalanceMatches(aliceToken, aliceUsd, 250.0);

        // 2. Transfer $75.25 from Alice to Bob (USD)
        MvcResult txResult = mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "tr-alice-bob-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fromAccountId": "%s",
                                  "toAccountId": "%s",
                                  "amount": 75.25,
                                  "description": "Invoice settlement",
                                  "reference": "INV-202"
                                }
                                """.formatted(aliceUsd, bobUsd)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("TRANSFER"))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andReturn();

        UUID transferTxId = UUID.fromString(
                objectMapper.readTree(txResult.getResponse().getContentAsString()).get("id").asText()
        );
        assertBalanceMatches(aliceToken, aliceUsd, 174.75);
        assertBalanceMatches(bobToken, bobUsd, 75.25);

        // 3. Withdraw $50.00 from Alice
        mockMvc.perform(post("/api/v1/withdrawals")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "wd-alice-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "accountId": "%s",
                                  "amount": 50.00,
                                  "description": "ATM withdrawal",
                                  "reference": "ATM-303"
                                }
                                """.formatted(aliceUsd)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("WITHDRAWAL"));

        assertBalanceMatches(aliceToken, aliceUsd, 124.75);

        // System settlement account reflects net customer inflows (-250 + 50 = -200)
        UUID usdSettlementId = SettlementAccountService.settlementAccountId("USD");
        assertBalanceMatches(adminToken, usdSettlementId, -200.0);

        // Statement entries newest first: WITHDRAWAL (-50 -> 124.75), TRANSFER (-75.25 -> 174.75), DEPOSIT (+250 -> 250)
        mockMvc.perform(get("/api/v1/accounts/{id}/entries", aliceUsd)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$.content[0].amount").value(50.0))
                .andExpect(jsonPath("$.content[0].balanceAfter").value(124.75))
                .andExpect(jsonPath("$.content[2].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[2].amount").value(250.0));

        // Transaction visibility: Bob can see the transfer he participated in, but NOT Alice's deposit
        mockMvc.perform(get("/api/v1/transactions/{id}", transferTxId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries.length()").value(2));

        mockMvc.perform(get("/api/v1/transactions/{id}", depositTxId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isForbidden());

        // Authorization & validation error cases
        mockMvc.perform(post("/api/v1/withdrawals")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                        .header("Idempotency-Key", "wd-hijack")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "accountId": "%s",
                                  "amount": 10.00
                                }
                                """.formatted(aliceUsd)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "tr-settlement-forbidden")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fromAccountId": "%s",
                                  "toAccountId": "%s",
                                  "amount": 10.00
                                }
                                """.formatted(aliceUsd, usdSettlementId)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "tr-fx-mismatch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fromAccountId": "%s",
                                  "toAccountId": "%s",
                                  "amount": 10.00
                                }
                                """.formatted(aliceUsd, bobEur)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.title").value("Currency Mismatch"));

        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "tr-nsf")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fromAccountId": "%s",
                                  "toAccountId": "%s",
                                  "amount": 9999.00
                                }
                                """.formatted(aliceUsd, bobUsd)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.title").value("Insufficient Funds"));

        // Missing Idempotency-Key header -> 400
        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fromAccountId": "%s",
                                  "toAccountId": "%s",
                                  "amount": 1.00
                                }
                                """.formatted(aliceUsd, bobUsd)))
                .andExpect(status().isBadRequest());

        // Reusing Idempotency-Key with a different payload -> 422 Unprocessable Entity (IDEMPOTENCY_KEY_REUSED)
        mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "dep-alice-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "accountId": "%s",
                                  "amount": 10.00
                                }
                                """.formatted(aliceUsd)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    private void assertBalanceMatches(String token, UUID accountId, double expected) throws Exception {
        mockMvc.perform(get("/api/v1/accounts/{id}/balance", accountId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("cached"))
                .andExpect(jsonPath("$.balance").value(expected));

        mockMvc.perform(get("/api/v1/accounts/{id}/balance", accountId)
                        .param("mode", "computed")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("computed"))
                .andExpect(jsonPath("$.balance").value(expected));
    }

    private UUID createWallet(String token, String name, String currency) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "type": "CUSTOMER_WALLET",
                                  "currency": "%s",
                                  "allowOverdraft": false
                                }
                                """.formatted(name, currency)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        return UUID.fromString(json.get("id").asText());
    }

    private String registerAndGetToken(String email, String fullName) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "fullName": "%s",
                                  "password": "Password123!"
                                }
                                """.formatted(email, fullName)))
                .andExpect(status().isAccepted());
        return loginAndGetToken(email, "Password123!");
    }

    private String loginAndGetToken(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "%s"
                                }
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }
}

