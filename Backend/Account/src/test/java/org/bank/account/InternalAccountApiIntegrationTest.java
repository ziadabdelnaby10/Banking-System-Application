package org.bank.account;

import com.jayway.jsonpath.JsonPath;
import org.bank.account.support.TestIdentity;
import org.bank.account.support.TestUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The service-to-service facts lookup Approval uses to verify a submitted account. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InternalAccountApiIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void identityPublicKeys(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
    }

    @Autowired MockMvc mvc;

    private final TestIdentity identity = TestIdentity.get();
    private final TestUser service = TestUser.admin().withPermissions(Set.of("ACCOUNT_LOOKUP"));

    @Test
    void aServiceTokenWithTheLookupPermissionSeesTheBranch() throws Exception {
        String accountId = open();

        facts(accountId, service).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(accountId))
                .andExpect(jsonPath("$.branchCode").value("BR001"));
    }

    @Test
    void callersWithoutTheLookupPermissionAreForbidden() throws Exception {
        String accountId = open();

        facts(accountId, TestUser.admin()).andExpect(status().isForbidden());
    }

    @Test
    void anUnknownAccountIsNotFound() throws Exception {
        facts(UUID.randomUUID().toString(), service).andExpect(status().isNotFound());
    }

    private ResultActions facts(String accountId, TestUser caller) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get("/internal/v1/accounts/" + accountId + "/facts")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(caller)));
    }

    private String open() throws Exception {
        String body = mvc.perform(MockMvcRequestBuilders.post("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(TestUser.teller("BR001")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"" + UUID.randomUUID() + "\",\"productCode\":\"SAVINGS_STD\","
                                + "\"currency\":\"EGP\",\"branchCode\":\"BR001\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }
}
