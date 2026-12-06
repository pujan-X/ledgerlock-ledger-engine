package com.ledgerlock.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerlock.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contract tests covering every API endpoint (success, validation error, 401, 403),
 * RFC 7807 Problem Details shape ("code" and "requestId"), and money precision/range rules.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ledgerlock.admin.seed.email=admin.contract@ledgerlock.dev",
        "ledgerlock.admin.seed.password=AdminStrongPass123!",
        "ledgerlock.admin.seed.full-name=Contract Admin",
        "ledgerlock.rate-limit.login-per-ip-per-minute=5000",
        "ledgerlock.rate-limit.login-per-email-per-minute=5000",
        "ledgerlock.rate-limit.money-movement-per-user-per-minute=5000",
        "ledgerlock.rate-limit.api-per-ip-per-minute=5000"
})
class ApiContractIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void everyEndpointEnforcesAuthRoleValidationSuccessAndRfc7807Shape() throws Exception {
        // Setup users and sample entities
        String aliceToken = registerAndLogin("alice.contract@ledgerlock.dev", "Alice Contract", "StrongPass#2026");
        String bobToken = registerAndLogin("bob.contract@ledgerlock.dev", "Bob Contract", "StrongPass#2026");
        JsonNode adminTokens = login("admin.contract@ledgerlock.dev", "AdminStrongPass123!");
        String adminToken = adminTokens.get("accessToken").asText();

        UUID aliceWallet = createWallet(aliceToken, "Alice Contract Wallet", "USD");
        UUID bobWallet = createWallet(bobToken, "Bob Contract Wallet", "USD");

        // 1. Unauthenticated (401) + RFC 7807 shape across all 14 protected endpoints
        List<String> protectedGets = List.of(
                "/api/v1/accounts",
                "/api/v1/accounts/" + aliceWallet,
                "/api/v1/accounts/" + aliceWallet + "/entries",
                "/api/v1/accounts/" + aliceWallet + "/balance",
                "/api/v1/transactions/" + UUID.randomUUID(),
                "/api/v1/admin/reconciliation/report",
                "/api/v1/admin/reconciliation/reports",
                "/api/v1/admin/audit"
        );
        for (String path : protectedGets) {
            assertProblem(mockMvc.perform(get(path)), 401, "UNAUTHORIZED");
        }

        List<String> protectedPosts = List.of(
                "/api/v1/accounts",
                "/api/v1/deposits",
                "/api/v1/withdrawals",
                "/api/v1/transfers",
                "/api/v1/transactions/" + UUID.randomUUID() + "/reverse",
                "/api/v1/admin/reconciliation/run"
        );
        for (String path : protectedPosts) {
            assertProblem(
                    mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}")),
                    401,
                    "UNAUTHORIZED"
            );
        }

        // 2. Auth endpoints: success + validation/error contracts
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"charlie.contract@ledgerlock.dev\",\"fullName\":\"Charlie\",\"password\":\"StrongPass#2026\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertProblem(
                mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"bad-email\",\"fullName\":\"\",\"password\":\"weak\"}")),
                400,
                "VALIDATION_ERROR"
        );
        assertProblem(
                mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice.contract@ledgerlock.dev\",\"password\":\"\"}")),
                400,
                "VALIDATION_ERROR"
        );
        assertProblem(
                mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice.contract@ledgerlock.dev\",\"password\":\"WrongPassword#99\"}")),
                401,
                "UNAUTHORIZED"
        );

        String bobRefresh = login("bob.contract@ledgerlock.dev", "StrongPass#2026").get("refreshToken").asText();
        assertProblem(
                mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"\"}")),
                400,
                "VALIDATION_ERROR"
        );
        MvcResult refreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(bobRefresh)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andReturn();
        String rotatedBobRefresh = objectMapper.readTree(refreshRes.getResponse().getContentAsString())
                .get("refreshToken").asText();

        assertProblem(
                mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"\"}")),
                400,
                "VALIDATION_ERROR"
        );
        mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(rotatedBobRefresh)))
                .andExpect(status().isNoContent());

        // 3. Account endpoints: success, 400 validation, 403 wrong role/ownership
        assertProblem(
                mockMvc.perform(post("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"type\":\"CUSTOMER_WALLET\",\"currency\":\"INVALID\"}")),
                400,
                "VALIDATION_ERROR"
        );
        assertProblem(
                mockMvc.perform(post("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Illegal Asset\",\"type\":\"ASSET\",\"currency\":\"USD\"}")),
                403,
                "FORBIDDEN"
        );

        mockMvc.perform(get("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());
        mockMvc.perform(get("/api/v1/accounts/" + aliceWallet)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(aliceWallet.toString()));
        assertProblem(
                mockMvc.perform(get("/api/v1/accounts/not-a-uuid")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)),
                400,
                "INVALID_PARAMETER"
        );
        assertProblem(
                mockMvc.perform(get("/api/v1/accounts/" + bobWallet)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)),
                403,
                "FORBIDDEN"
        );

        mockMvc.perform(get("/api/v1/accounts/" + aliceWallet + "/entries")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk());
        assertProblem(
                mockMvc.perform(get("/api/v1/accounts/" + bobWallet + "/entries")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)),
                403,
                "FORBIDDEN"
        );

        mockMvc.perform(get("/api/v1/accounts/" + aliceWallet + "/balance?mode=computed")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("computed"));
        assertProblem(
                mockMvc.perform(get("/api/v1/accounts/" + aliceWallet + "/balance?mode=magic")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)),
                400,
                "INVALID_REQUEST"
        );
        assertProblem(
                mockMvc.perform(get("/api/v1/accounts/" + bobWallet + "/balance")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)),
                403,
                "FORBIDDEN"
        );

        // 4. Ledger endpoints: deposit, transfer, withdrawal, get tx, reverse tx
        assertProblem(
                mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "bad-dep")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")),
                400,
                "VALIDATION_ERROR"
        );
        assertProblem(
                mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "forbidden-dep")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"%s\",\"amount\":10.00}".formatted(bobWallet))),
                403,
                "FORBIDDEN"
        );
        MvcResult depRes = mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "contract-dep-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"%s\",\"amount\":100.00,\"description\":\"Contract dep\"}".formatted(aliceWallet)))
                .andExpect(status().isCreated())
                .andReturn();
        String depTxId = objectMapper.readTree(depRes.getResponse().getContentAsString()).get("id").asText();

        assertProblem(
                mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "bad-tx")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")),
                400,
                "VALIDATION_ERROR"
        );
        assertProblem(
                mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                        .header("Idempotency-Key", "forbidden-tx")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"amount\":5.00}"
                                .formatted(aliceWallet, bobWallet))),
                403,
                "FORBIDDEN"
        );
        MvcResult txRes = mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "contract-tx-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"amount\":40.00}"
                                .formatted(aliceWallet, bobWallet)))
                .andExpect(status().isCreated())
                .andReturn();
        String transferTxId = objectMapper.readTree(txRes.getResponse().getContentAsString()).get("id").asText();

        assertProblem(
                mockMvc.perform(post("/api/v1/withdrawals")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "bad-wd")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")),
                400,
                "VALIDATION_ERROR"
        );
        assertProblem(
                mockMvc.perform(post("/api/v1/withdrawals")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "forbidden-wd")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"%s\",\"amount\":10.00}".formatted(bobWallet))),
                403,
                "FORBIDDEN"
        );
        mockMvc.perform(post("/api/v1/withdrawals")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "contract-wd-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"%s\",\"amount\":10.00}".formatted(aliceWallet)))
                .andExpect(status().isCreated());

        // GET transaction/{id}: success, 400 malformed UUID, 403 unrelated customer
        mockMvc.perform(get("/api/v1/transactions/" + transferTxId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries.length()").value(2));
        assertProblem(
                mockMvc.perform(get("/api/v1/transactions/invalid-uuid")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)),
                400,
                "INVALID_PARAMETER"
        );
        assertProblem(
                mockMvc.perform(get("/api/v1/transactions/" + depTxId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)),
                403,
                "FORBIDDEN"
        );

        // POST transactions/{id}/reverse: 403 customer, 400 invalid UUID/missing key, 201 admin
        assertProblem(
                mockMvc.perform(post("/api/v1/transactions/" + transferTxId + "/reverse")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "cust-rev-forbidden")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Not allowed\"}")),
                403,
                "FORBIDDEN"
        );
        assertProblem(
                mockMvc.perform(post("/api/v1/transactions/not-a-uuid/reverse")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header("Idempotency-Key", "admin-rev-badid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")),
                400,
                "INVALID_PARAMETER"
        );
        mockMvc.perform(post("/api/v1/transactions/" + transferTxId + "/reverse")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header("Idempotency-Key", "admin-rev-ok")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Contract test reversal\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("REVERSAL"));

        // 5. Admin endpoints: 403 customer, 200 admin
        for (String adminGet : List.of(
                "/api/v1/admin/reconciliation/report",
                "/api/v1/admin/reconciliation/reports",
                "/api/v1/admin/audit"
        )) {
            assertProblem(
                    mockMvc.perform(get(adminGet).header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)),
                    403,
                    "FORBIDDEN"
            );
        }
        assertProblem(
                mockMvc.perform(post("/api/v1/admin/reconciliation/run")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)),
                403,
                "FORBIDDEN"
        );

        mockMvc.perform(post("/api/v1/admin/reconciliation/run")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"));
        mockMvc.perform(get("/api/v1/admin/reconciliation/report")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"));
        mockMvc.perform(get("/api/v1/admin/reconciliation/reports")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("OK"));
        mockMvc.perform(get("/api/v1/admin/audit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());
    }

    @Test
    void moneyAmountsValidateFourDecimalsRejectFiveZeroNegativeAndHandleHugeValuesWithoutOverflow() throws Exception {
        String aliceToken = registerAndLogin("money.contract@ledgerlock.dev", "Money Contract", "StrongPass#2026");
        UUID walletA = createWallet(aliceToken, "Precision Wallet A", "USD");
        UUID walletB = createWallet(aliceToken, "Precision Wallet B", "USD");

        // 4-decimal precision accepted
        mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "amt-4dec-dep")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"%s\",\"amount\":12.3456}".formatted(walletA)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "amt-4dec-tx")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"amount\":1.2345}"
                                .formatted(walletA, walletB)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/withdrawals")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "amt-4dec-wd")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"%s\",\"amount\":0.0001}".formatted(walletA)))
                .andExpect(status().isCreated());

        // 5 decimals rejected (400 INVALID_AMOUNT)
        assertProblem(
                mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "amt-5dec")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"%s\",\"amount\":1.23456}".formatted(walletA))),
                400,
                "INVALID_AMOUNT"
        );

        // Zero and negative rejected (400 INVALID_AMOUNT)
        for (String badAmount : List.of("0", "0.0000", "-1.00", "-0.0001")) {
            assertProblem(
                    mockMvc.perform(post("/api/v1/deposits")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                            .header("Idempotency-Key", "amt-bad-" + badAmount.replace('.', '_').replace('-', 'n'))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"accountId\":\"%s\",\"amount\":%s}".formatted(walletA, badAmount))),
                    400,
                    "INVALID_AMOUNT"
            );
        }

        // Huge value exceeding Long.MAX_VALUE / 10000 (9.22e14) yet within NUMERIC(19, 4) succeeds without overflow
        mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "amt-huge-valid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"%s\",\"amount\":500000000000000.1234}".formatted(walletB)))
                .andExpect(status().isCreated());

        MvcResult hugeBalRes = mockMvc.perform(get("/api/v1/accounts/" + walletB + "/balance?mode=computed")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andReturn();
        ObjectMapper exactMapper = objectMapper.copy().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        assertThat(exactMapper.readTree(hugeBalRes.getResponse().getContentAsString()).get("balance").decimalValue())
                .isEqualByComparingTo("500000000000001.3579");

        // Amount exceeding NUMERIC(19, 4) column capacity is cleanly rejected with 400 INVALID_AMOUNT (never 500)
        assertProblem(
                mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "amt-too-huge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"%s\",\"amount\":1000000000000000.0000}".formatted(walletB))),
                400,
                "INVALID_AMOUNT"
        );
    }

    private void assertProblem(ResultActions actions, int expectedStatus, String expectedCode) throws Exception {
        MvcResult res = actions.andReturn();
        assertThat(res.getResponse().getStatus()).isEqualTo(expectedStatus);
        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        assertThat(json.path("status").asInt()).isEqualTo(expectedStatus);
        assertThat(json.path("code").asText()).isEqualTo(expectedCode);
        assertThat(json.path("requestId").asText()).isNotBlank();
        assertThat(res.getResponse().getHeader("X-Request-ID")).isEqualTo(json.path("requestId").asText());
    }

    private String registerAndLogin(String email, String fullName, String password) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"fullName\":\"%s\",\"password\":\"%s\"}"
                                .formatted(email, fullName, password)))
                .andExpect(status().isAccepted());
        return login(email, password).get("accessToken").asText();
    }

    private JsonNode login(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private UUID createWallet(String token, String name, String currency) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"%s\",\"type\":\"CUSTOMER_WALLET\",\"currency\":\"%s\"}"
                                .formatted(name, currency)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText());
    }
}
