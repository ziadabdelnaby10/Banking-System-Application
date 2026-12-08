package org.bank.customer;

import com.jayway.jsonpath.JsonPath;
import org.bank.customer.support.TestIdentity;
import org.bank.customer.support.TestUser;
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

/** The service-to-service eligibility lookup used by Account before it opens an account. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InternalCustomerApiIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void identityPublicKeys(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
    }

    @Autowired MockMvc mvc;

    private final TestIdentity identity = TestIdentity.get();
    private final TestUser service = TestUser.admin().withPermissions(Set.of("CUSTOMER_LOOKUP"));

    @Test
    void aServiceTokenWithTheLookupPermissionSeesStandingAndBranch() throws Exception {
        String customerId = register("BR001");

        lookup(customerId, service).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(customerId))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.kycStatus").value("PENDING"))
                .andExpect(jsonPath("$.branchCode").value("BR001"))
                .andExpect(jsonPath("$.nationalId").doesNotExist())
                .andExpect(jsonPath("$.fullName").doesNotExist());
    }

    @Test
    void callersWithoutTheLookupPermissionAreForbidden() throws Exception {
        String customerId = register("BR001");

        lookup(customerId, TestUser.admin()).andExpect(status().isForbidden());
        lookup(customerId, TestUser.teller("BR001")).andExpect(status().isForbidden());
    }

    @Test
    void theContactEndpointNeedsItsOwnPermissionAndReturnsUnmaskedDetails() throws Exception {
        String customerId = register("BR001");
        TestUser notifier = TestUser.admin().withPermissions(Set.of("CUSTOMER_CONTACT_LOOKUP"));

        mvc.perform(MockMvcRequestBuilders.get("/internal/v1/customers/" + customerId + "/contact")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(notifier)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(org.hamcrest.Matchers.endsWith("@bank.test")))
                .andExpect(jsonPath("$.email").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("*"))))
                .andExpect(jsonPath("$.phone").value("+201001234567"));
        for (TestUser other : new TestUser[]{service, TestUser.admin(), TestUser.teller("BR001")}) {
            mvc.perform(MockMvcRequestBuilders.get("/internal/v1/customers/" + customerId + "/contact")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(other)))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(MockMvcRequestBuilders.get("/internal/v1/customers/" + UUID.randomUUID() + "/contact")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(notifier)))
                .andExpect(status().isNotFound());
    }

    @Test
    void anUnknownCustomerIsNotFound() throws Exception {
        lookup(UUID.randomUUID().toString(), service).andExpect(status().isNotFound());
    }

    private ResultActions lookup(String customerId, TestUser caller) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get("/internal/v1/customers/" + customerId + "/eligibility")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(caller)));
    }

    private String register(String branch) throws Exception {
        String nationalId = "NID" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase();
        String body = mvc.perform(MockMvcRequestBuilders.post("/api/v1/customers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(TestUser.teller(branch)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Lookup Test\",\"dateOfBirth\":\"1990-05-17\",\"nationalId\":\"" + nationalId
                                + "\",\"branchCode\":\"" + branch + "\",\"email\":\"" + nationalId.toLowerCase() + "@bank.test\",\"phone\":\"+201001234567\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }
}
