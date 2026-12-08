package org.bank.approval;

import com.jayway.jsonpath.JsonPath;
import org.bank.approval.support.TestIdentity;
import org.bank.approval.support.TestUser;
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

/** AP4/I3: with per-type deciding on, APPROVAL_DECIDE alone is not enough. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "bank.approval.per-type-decide.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApprovalPerTypeDecideIntegrationTest {

    private static final String BASE = "/api/v1/approvals/tasks";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void identityPublicKeys(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
    }

    @Autowired MockMvc mvc;

    private final TestIdentity identity = TestIdentity.get();
    private final TestUser teller = TestUser.teller("BR001");

    @Test
    void aCheckerWithoutTheTypePermissionCannotApproveOrReject() throws Exception {
        TestUser generalChecker = TestUser.manager("BR001");

        String id = submitFreeze();
        decide(id, "approve", generalChecker).andExpect(status().isForbidden());
        decide(id, "reject", generalChecker).andExpect(status().isForbidden());
    }

    @Test
    void aCheckerWithTheTypePermissionCanDecideThatTypeOnly() throws Exception {
        TestUser accountChecker = TestUser.manager("BR001").withPermissions(
                Set.of("APPROVAL_VIEW", "APPROVAL_CREATE", "APPROVAL_DECIDE", "APPROVAL_DECIDE_ACCOUNT"));

        decide(submitFreeze(), "approve", accountChecker).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        String transaction = JsonPath.read(send(MockMvcRequestBuilders.post(BASE), teller, """
                {"policyCode":"HIGH_VALUE_TRANSFER","entityType":"TRANSACTION","entityId":"%s","action":"POST_TRANSACTION",\
                "branchCode":"BR001","amount":999999999.00,"currency":"EGP"}""".formatted(UUID.randomUUID()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        decide(transaction, "approve", accountChecker).andExpect(status().isForbidden());
    }

    private String submitFreeze() throws Exception {
        String body = send(MockMvcRequestBuilders.post(BASE), teller, """
                {"policyCode":"ACCOUNT_FREEZE","entityType":"ACCOUNT","entityId":"%s","action":"FREEZE","branchCode":"BR001"}"""
                .formatted(UUID.randomUUID())).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private ResultActions decide(String id, String decision, TestUser checker) throws Exception {
        return send(MockMvcRequestBuilders.post(BASE + "/" + id + "/" + decision), checker, "{\"reason\":\"Reviewed\"}");
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               TestUser caller, String json) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(caller))
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }
}
