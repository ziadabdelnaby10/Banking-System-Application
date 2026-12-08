package org.bank.notification;

import com.jayway.jsonpath.JsonPath;
import org.bank.notification.support.TestIdentity;
import org.bank.notification.support.TestUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** N13: with branch scoping on, a branch-bound viewer sees only their own branch's notifications. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "bank.notification.access.branch-scope=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NotificationBranchScopeIntegrationTest {

    private static final String BASE = "/api/v1/notifications";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void identityPublicKeys(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
    }

    @Autowired MockMvc mvc;
    @MockitoBean JavaMailSender mailSender;

    private final TestIdentity identity = TestIdentity.get();
    private final TestUser admin = TestUser.admin();
    private final TestUser manager = TestUser.manager("BR001");

    @Test
    void aBranchBoundViewerSeesAndActsOnOnlyTheirOwnBranch() throws Exception {
        String correlation = "scope-" + UUID.randomUUID();
        String own = queue("BR001", correlation);
        String other = queue("BR002", correlation);
        queue(null, correlation);

        send(MockMvcRequestBuilders.get(BASE + "?correlationId=" + correlation), manager).andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(own));
        send(MockMvcRequestBuilders.get(BASE + "/" + own), manager).andExpect(status().isOk());
        send(MockMvcRequestBuilders.get(BASE + "/" + other), manager).andExpect(status().isNotFound());
        send(MockMvcRequestBuilders.get(BASE + "/" + other + "/attempts"), manager).andExpect(status().isNotFound());
        send(MockMvcRequestBuilders.post(BASE + "/" + other + "/cancel"), manager).andExpect(status().isNotFound());

        send(MockMvcRequestBuilders.get(BASE + "?correlationId=" + correlation), admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(3)));
        send(MockMvcRequestBuilders.get(BASE + "/" + other), admin).andExpect(status().isOk());
    }

    private String queue(String branch, String correlation) throws Exception {
        String branchField = branch == null ? "" : ",\"branchCode\":\"" + branch + "\"";
        String body = mvc.perform(MockMvcRequestBuilders.post(BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(admin))
                        .header("X-Correlation-Id", correlation)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipient\":\"user@bank.test\",\"subject\":\"Hello\",\"body\":\"Body\"" + branchField + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private ResultActions send(MockHttpServletRequestBuilder request, TestUser caller) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(caller)));
    }
}
