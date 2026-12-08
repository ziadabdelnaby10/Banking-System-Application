package org.bank.identity;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Client-credentials tokens for services: issuance, claims, and what a service token can not do. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
class ServiceTokenIntegrationTest {

    private static final String TOKEN_URI = "/internal/v1/auth/token";
    private static final String SECRET = "dev-transaction-secret-change-me";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired MockMvc mvc;

    @Test
    void aRegisteredServiceGetsAShortLivedTokenWithOnlyItsOwnPermissions() throws Exception {
        String body = mvc.perform(post(TOKEN_URI).contentType(MediaType.APPLICATION_JSON).content(credentials("transaction-service", SECRET)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn().getResponse().getContentAsString();

        assertEquals("Bearer", JsonPath.read(body, "$.tokenType"));
        assertEquals(300, ((Number) JsonPath.read(body, "$.expiresIn")).intValue());

        String payload = new String(Base64.getUrlDecoder().decode(((String) JsonPath.read(body, "$.accessToken")).split("\\.")[1]),
                StandardCharsets.UTF_8);
        assertEquals("00000000-0000-7000-8000-0000000005a1", JsonPath.read(payload, "$.sub"));
        assertEquals("svc:transaction-service", JsonPath.read(payload, "$.preferred_username"));
        assertEquals(List.of("SERVICE"), JsonPath.read(payload, "$.roles"));
        assertEquals(List.of("LEDGER_POST"), JsonPath.read(payload, "$.permissions"));
        assertFalse(payload.contains("branch"), "service tokens are not branch-scoped to a user");
    }

    @Test
    void aWrongSecretAndAnUnknownClientAreIndistinguishable() throws Exception {
        String wrongSecret = mvc.perform(post(TOKEN_URI).contentType(MediaType.APPLICATION_JSON).content(credentials("transaction-service", "nope")))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String unknownClient = mvc.perform(post(TOKEN_URI).contentType(MediaType.APPLICATION_JSON).content(credentials("ghost-service", "nope")))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();

        assertEquals((String) JsonPath.read(wrongSecret, "$.code"), JsonPath.read(unknownClient, "$.code"));
        assertEquals((String) JsonPath.read(wrongSecret, "$.message"), JsonPath.read(unknownClient, "$.message"));
    }

    @Test
    void aServiceTokenCannotReachAdminEndpoints() throws Exception {
        String body = mvc.perform(post(TOKEN_URI).contentType(MediaType.APPLICATION_JSON).content(credentials("transaction-service", SECRET)))
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.accessToken");

        mvc.perform(get("/api/v1/admin/login-attempts").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void tellersNoLongerHoldLedgerPost() throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"teller1\",\"password\":\"Dev@Passw0rd!2026\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String payload = new String(Base64.getUrlDecoder().decode(((String) JsonPath.read(body, "$.tokens.accessToken")).split("\\.")[1]),
                StandardCharsets.UTF_8);

        List<String> permissions = JsonPath.read(payload, "$.permissions");
        assertFalse(permissions.contains("LEDGER_POST"), permissions.toString());
        assertTrue(permissions.contains("TRANSACTION_CREATE"));
    }

    @Test
    void missingCredentialsFailValidation() throws Exception {
        mvc.perform(post(TOKEN_URI).contentType(MediaType.APPLICATION_JSON).content("{\"clientId\":\"transaction-service\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    private static String credentials(String clientId, String secret) {
        return "{\"clientId\":\"" + clientId + "\",\"clientSecret\":\"" + secret + "\"}";
    }
}
