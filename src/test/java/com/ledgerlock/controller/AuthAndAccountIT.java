package com.ledgerlock.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerlock.config.JwtProperties;
import com.ledgerlock.domain.entity.User;
import com.ledgerlock.repository.AuditLogRepository;
import com.ledgerlock.repository.UserRepository;
import com.ledgerlock.security.JwtTokenProvider;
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

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import javax.crypto.SecretKey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ledgerlock.admin.seed.email=admin@ledgerlock.dev",
        "ledgerlock.admin.seed.password=AdminSecret123!",
        "ledgerlock.admin.seed.full-name=Root Admin",
        "management.health.redis.enabled=false",
        "spring.data.redis.timeout=250ms",
        "ledgerlock.rate-limit.login-per-ip-per-minute=100",
        "ledgerlock.rate-limit.api-per-ip-per-minute=500"
})
class AuthAndAccountIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private JwtProperties jwtProperties;

    @Test
    void publicEndpointsDoNotRequireAuthentication() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk());
    }

    @Test
    void registerAlwaysCreatesCustomerLoginRefreshAndAdminBootstrapWork() throws Exception {
        // Attempt to inject a role field during self-registration; must still produce CUSTOMER only
        String registerPayload = """
                {
                  "email": "customer1@ledgerlock.dev",
                  "fullName": "Customer One",
                  "password": "Password123!",
                  "role": "ADMIN"
                }
                """;

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerPayload))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));

        // Login succeeds with BCrypt-verified credentials and issues CUSTOMER-only tokens
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "customer1@ledgerlock.dev",
                                  "password": "Password123!"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresInSeconds").value(900))
                .andExpect(jsonPath("$.user.roles[0]").value("CUSTOMER"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();

        JsonNode loginJson = objectMapper.readTree(loginResult.getResponse().getContentAsString());
        String refreshToken = loginJson.get("refreshToken").asText();
        String accessToken = loginJson.get("accessToken").asText();

        // Refresh returns a new access token
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());

        // Access token rejected on refresh endpoint
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + accessToken + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("Unauthorized"));

        // Seeded ADMIN user can log in
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "admin@ledgerlock.dev",
                                  "password": "AdminSecret123!"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.roles[0]").value("ADMIN"));
    }

    @Test
    void rejectsMissingTamperedAndExpiredTokensWithProblemDetails() throws Exception {
        // Missing token
        mockMvc.perform(get("/api/v1/accounts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Tampered token
        String validToken = registerAndGetToken("tamper@ledgerlock.dev", "Tamper User");
        String tampered = validToken.substring(0, validToken.length() - 4) + "ABCD";
        mockMvc.perform(get("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tampered))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Expired token
        User user = userRepository.findByEmailIgnoreCase("tamper@ledgerlock.dev").orElseThrow();
        JwtTokenProvider expiredProvider = new JwtTokenProvider(
                new JwtProperties(jwtProperties.secret(), 1L, 604_800_000L)
        );
        String expiredToken = expiredProvider.generateAccessToken(user);
        Thread.sleep(15L);

        mockMvc.perform(get("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void rejectsEncryptedStyleJweAndZipHeaderTokensWith401() throws Exception {
        // 5-part compact JWE-style token advertising DEF compression
        String jweHeader = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"dir\",\"enc\":\"A256GCM\",\"zip\":\"DEF\"}".getBytes(StandardCharsets.UTF_8));
        String bogusJwe = jweHeader + "..dGVzdGl2.cGF5bG9hZA.dGFn";

        mockMvc.perform(get("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bogusJwe))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        // Signed JWS carrying a "zip" header must also be rejected with 401
        SecretKey key = Keys.hmacShaKeyFor(jwtProperties.secret().getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        String zippedJws = Jwts.builder()
                .header().add("zip", "DEF").and()
                .id(UUID.randomUUID().toString())
                .subject(UUID.randomUUID().toString())
                .claim("email", "zip@ledgerlock.dev")
                .claim("roles", List.of("CUSTOMER"))
                .claim("token_type", "ACCESS")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(60)))
                .signWith(key)
                .compact();

        mockMvc.perform(get("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + zippedJws))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void enforcesAccountOwnershipCurrencyValidationAndAuditLogging() throws Exception {
        String aliceToken = registerAndGetToken("alice.acct@ledgerlock.dev", "Alice");
        String bobToken = registerAndGetToken("bob.acct@ledgerlock.dev", "Bob");
        String adminToken = loginAndGetToken("admin@ledgerlock.dev", "AdminSecret123!");

        // Invalid ISO 4217 currency rejected with RFC 7807 400
        mockMvc.perform(post("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Invalid Wallet",
                                  "type": "CUSTOMER_WALLET",
                                  "currency": "ZZZ",
                                  "allowOverdraft": false
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation Error"))
                .andExpect(jsonPath("$.errors.currency").exists());

        // Alice creates a valid USD wallet
        long auditBefore = auditLogRepository.count();
        MvcResult aliceCreate = mockMvc.perform(post("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Alice USD Wallet",
                                  "type": "CUSTOMER_WALLET",
                                  "currency": "usd",
                                  "allowOverdraft": false
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.balance").value(0))
                .andReturn();

        UUID aliceAccountId = UUID.fromString(
                objectMapper.readTree(aliceCreate.getResponse().getContentAsString()).get("id").asText()
        );
        assertThat(auditLogRepository.count()).isEqualTo(auditBefore + 1);

        // Bob creates his own EUR wallet
        MvcResult bobCreate = mockMvc.perform(post("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Bob EUR Wallet",
                                  "type": "CUSTOMER_WALLET",
                                  "currency": "EUR",
                                  "allowOverdraft": false
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        UUID bobAccountId = UUID.fromString(
                objectMapper.readTree(bobCreate.getResponse().getContentAsString()).get("id").asText()
        );

        // Bob tries to read Alice's account -> must return 403 (NOT 404)
        mockMvc.perform(get("/api/v1/accounts/{id}", aliceAccountId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        // Customer cannot create ASSET or EQUITY system accounts -> 403 Forbidden
        mockMvc.perform(post("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Unauthorized Asset",
                                  "type": "ASSET",
                                  "currency": "USD",
                                  "allowOverdraft": false
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        // Admin CAN create an ASSET clearing account
        mockMvc.perform(post("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Treasury Clearing USD",
                                  "type": "ASSET",
                                  "currency": "USD",
                                  "allowOverdraft": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("ASSET"))
                .andExpect(jsonPath("$.allowOverdraft").value(true));

        // Alice's paginated list only shows Alice's account
        mockMvc.perform(get("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(aliceAccountId.toString()));

        // Admin can view Alice's account and sees all accounts
        mockMvc.perform(get("/api/v1/accounts/{id}", aliceAccountId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(aliceAccountId.toString()));

        mockMvc.perform(get("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id").value(org.hamcrest.Matchers.hasItems(
                        aliceAccountId.toString(), bobAccountId.toString()
                )));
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
