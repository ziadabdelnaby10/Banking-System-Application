package org.bank.approval;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import org.bank.approval.support.TestIdentity;
import org.bank.approval.support.TestUser;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end checks of the Approval service against a real PostgreSQL (Flyway schema, constraints, partial unique
 * index), with requests authenticated by tokens in the format Identity issues. Skipped when Docker is unavailable.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApprovalApiIntegrationTest {

    private static final String BASE = "/api/v1/approvals/tasks";
    private static final String POLICIES = "/api/v1/approvals/policies";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void identityPublicKeys(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
    }

    @Autowired MockMvc mvc;
    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired JdbcTemplate jdbc;

    private final TestIdentity identity = TestIdentity.get();
    private final TestUser teller = TestUser.teller("BR001");
    private final TestUser manager = TestUser.manager("BR001");

    @Nested
    class SecurityAndValidation {

        @Test
        void callersWithoutAValidTokenAreRejected() throws Exception {
            mvc.perform(MockMvcRequestBuilders.get(BASE)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
            mvc.perform(MockMvcRequestBuilders.get(BASE)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.forgedTokenFor(teller)))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        void permissionsGateEachOperation() throws Exception {
            String id = pendingFreeze(teller, "BR001");

            send(post(BASE), TestUser.auditor(), freeze(UUID.randomUUID(), "BR001")).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            send(get(BASE), TestUser.auditor()).andExpect(status().isOk());
            send(post(BASE + "/" + id + "/approve"), teller, reason("Looks fine")).andExpect(status().isForbidden());
            send(get(BASE + "/inbox"), teller).andExpect(status().isForbidden());
            send(get(POLICIES), teller).andExpect(status().isOk());
            send(put(POLICIES + "/ACCOUNT_FREEZE"), manager, policyBody("null", true, true)).andExpect(status().isForbidden());
        }

        @Test
        void invalidRequestsAreRejectedWithFieldViolations() throws Exception {
            send(post(BASE), teller, "{}").andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            send(post(BASE), teller, freezeWith("account_freeze", "BR001", ""))
                    .andExpect(status().isUnprocessableContent());

            String id = pendingFreeze(teller, "BR001");
            send(post(BASE + "/" + id + "/approve"), manager, reason("no")).andExpect(status().isUnprocessableContent());
            send(post(BASE + "/" + id + "/approve"), manager, "{}").andExpect(status().isUnprocessableContent());
            send(get(POLICIES + "/not-a-code"), manager).andExpect(status().isUnprocessableContent());
        }

        @Test
        void unsupportedSortPropertiesAreRejected() throws Exception {
            send(get(BASE + "?sort=makerId"), teller).andExpect(status().isBadRequest());
        }
    }

    @Nested
    class Lifecycle {

        @Test
        void makerSubmitsCheckerApproves() throws Exception {
            UUID entity = UUID.randomUUID();

            String response = send(post(BASE), teller, freeze(entity, "BR001")).andExpect(status().isCreated())
                    .andExpect(header().string("Location", startsWith("http://localhost/api/v1/approvals/tasks/")))
                    .andExpect(jsonPath("$.status").value("PENDING"))
                    .andExpect(jsonPath("$.makerId").value(teller.id().toString()))
                    .andReturn().getResponse().getContentAsString();
            String id = JsonPath.read(response, "$.id");

            send(post(BASE + "/" + id + "/approve"), manager, reason("Verified with the customer"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("APPROVED"))
                    .andExpect(jsonPath("$.checkerId").value(manager.id().toString()))
                    .andExpect(jsonPath("$.reason").value("Verified with the customer"));

            assertThat(outbox(id)).containsExactly("approval.created", "approval.approved");
        }

        @Test
        void checkerCanReject() throws Exception {
            String id = pendingFreeze(teller, "BR001");

            send(post(BASE + "/" + id + "/reject"), manager, reason("Not enough evidence"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));

            assertThat(outbox(id)).containsExactly("approval.created", "approval.rejected");
        }

        @Test
        void theMakerCannotDecideTheirOwnTask() throws Exception {
            TestUser maker = TestUser.manager("BR001");
            String id = pendingFreeze(maker, "BR001");

            send(post(BASE + "/" + id + "/approve"), maker, reason("approving myself"))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
            send(get(BASE + "/" + id), maker).andExpect(jsonPath("$.status").value("PENDING"));
        }

        @Test
        void aDecidedTaskCannotBeDecidedAgain() throws Exception {
            String id = pendingFreeze(teller, "BR001");
            send(post(BASE + "/" + id + "/approve"), manager, reason("first decision")).andExpect(status().isOk());

            send(post(BASE + "/" + id + "/reject"), TestUser.manager("BR001"), reason("second decision"))
                    .andExpect(status().isUnprocessableContent());
        }

        @Test
        void onlyTheMakerCanCancel() throws Exception {
            String id = pendingFreeze(teller, "BR001");

            send(post(BASE + "/" + id + "/cancel"), TestUser.teller("BR001"), reason("not my task"))
                    .andExpect(status().isUnprocessableContent());
            send(post(BASE + "/" + id + "/cancel"), teller, reason("no longer needed")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"));

            assertThat(outbox(id)).containsExactly("approval.created", "approval.cancelled");
        }

        @Test
        void aSecondPendingTaskForTheSameOperationIsAConflict() throws Exception {
            UUID entity = UUID.randomUUID();
            send(post(BASE), teller, freeze(entity, "BR001")).andExpect(status().isCreated());

            send(post(BASE), teller, freeze(entity, "BR001")).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DUPLICATE_RESOURCE"));
        }

        @Test
        void anOperationCanBeSubmittedAgainAfterTheFirstTaskIsDecided() throws Exception {
            UUID entity = UUID.randomUUID();
            String first = JsonPath.read(send(post(BASE), teller, freeze(entity, "BR001")).andReturn().getResponse()
                    .getContentAsString(), "$.id");
            send(post(BASE + "/" + first + "/reject"), manager, reason("try later")).andExpect(status().isOk());

            send(post(BASE), teller, freeze(entity, "BR001")).andExpect(status().isCreated());
        }
    }

    @Nested
    class Policies {

        @Test
        void thresholdPolicyNeedsAnAmountAtOrAboveTheThreshold() throws Exception {
            send(post(BASE), teller, transfer(null, null, "50000.00")).andExpect(status().isUnprocessableContent());
            send(post(BASE), teller, transfer("49999.99", "EGP", "50000.00")).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
            send(post(BASE), teller, transfer("50000.00", "EGP", "50000.00")).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.amount").value(50000.00));
        }

        @Test
        void unknownPolicyIs404() throws Exception {
            send(post(BASE), teller, freezeWith("NO_SUCH_POLICY", "BR001", UUID.randomUUID().toString()))
                    .andExpect(status().isNotFound());
        }

        @Test
        void disabledPolicyDoesNotAcceptTasksAndCanBeSwitchedBackOn() throws Exception {
            TestUser admin = TestUser.admin();
            send(put(POLICIES + "/CUSTOMER_CLOSE"), admin, policyBody("null", true, false)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.enabled").value(false));

            send(post(BASE), teller, freezeWith("CUSTOMER_CLOSE", "BR001", UUID.randomUUID().toString()))
                    .andExpect(status().isUnprocessableContent());

            send(put(POLICIES + "/CUSTOMER_CLOSE"), admin, policyBody("null", true, true)).andExpect(status().isOk());
            send(get(POLICIES + "/CUSTOMER_CLOSE"), teller).andExpect(jsonPath("$.enabled").value(true));
        }

        @Test
        void policyEditsAreRecordedWithBeforeAndAfterValues() throws Exception {
            TestUser admin = TestUser.admin();
            send(put(POLICIES + "/ACCOUNT_CLOSE"), admin, policyBody("500.00", true, false)).andExpect(status().isOk());

            send(get(POLICIES + "/ACCOUNT_CLOSE/history"), admin).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].policyCode").value("ACCOUNT_CLOSE"))
                    .andExpect(jsonPath("$[0].oldEnabled").value(true))
                    .andExpect(jsonPath("$[0].newEnabled").value(false))
                    .andExpect(jsonPath("$[0].newThreshold").value(500.00));
            send(get(POLICIES + "/ACCOUNT_CLOSE/history"), teller).andExpect(status().isForbidden());
            send(get(POLICIES + "/NO_SUCH/history"), admin).andExpect(status().isNotFound());
            send(put(POLICIES + "/ACCOUNT_CLOSE"), admin, policyBody("null", true, true)).andExpect(status().isOk());
        }

        @Test
        void seededPoliciesAreListedInCodeOrder() throws Exception {
            send(get(POLICIES), teller).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].policyCode").value("ACCOUNT_CLOSE"))
                    .andExpect(jsonPath("$", hasSize(7)));
        }
    }

    @Nested
    class BranchScopeAndInbox {

        @Test
        void tasksOutsideTheCallersBranchAreInvisible() throws Exception {
            TestUser otherBranch = TestUser.manager("BR002");
            String id = pendingFreeze(teller, "BR001");

            send(get(BASE + "/" + id), otherBranch).andExpect(status().isNotFound());
            send(post(BASE + "/" + id + "/approve"), otherBranch, reason("not my branch")).andExpect(status().isNotFound());
            send(post(BASE), otherBranch, freeze(UUID.randomUUID(), "BR001")).andExpect(status().isNotFound());
            send(get(BASE + "/" + id), TestUser.admin()).andExpect(status().isOk());
        }

        @Test
        void inboxShowsPendingTasksOfTheBranchExceptTheCallersOwn() throws Exception {
            TestUser maker = TestUser.manager("BR001");
            String foreign = pendingFreeze(teller, "BR001");
            String own = pendingFreeze(maker, "BR001");
            String otherBranch = pendingFreeze(TestUser.teller("BR002"), "BR002");

            String inbox = send(get(BASE + "/inbox?size=100"), maker).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            List<String> ids = JsonPath.read(inbox, "$.content[*].id");

            assertThat(ids).contains(foreign).doesNotContain(own, otherBranch);
        }

        @Test
        void decidedTasksLeaveTheInbox() throws Exception {
            String id = pendingFreeze(teller, "BR001");
            send(post(BASE + "/" + id + "/approve"), manager, reason("all good")).andExpect(status().isOk());

            String inbox = send(get(BASE + "/inbox?size=100"), TestUser.manager("BR001")).andReturn().getResponse()
                    .getContentAsString();
            List<String> ids = JsonPath.read(inbox, "$.content[*].id");
            assertThat(ids).doesNotContain(id);
        }

        @Test
        void searchFiltersByStatusAndUsesAConstantNumberOfStatements() throws Exception {
            for (int i = 0; i < 5; i++) {
                pendingFreeze(teller, "BR001");
            }
            Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();

            statistics.clear();
            send(get(BASE + "?status=PENDING&size=3"), teller).andExpect(status().isOk())
                    .andExpect(jsonPath("$.content", hasSize(3)))
                    .andExpect(jsonPath("$.content[0].status").value("PENDING"));

            // One page query and one count query, however many rows are returned.
            assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(2);
        }

        @Test
        void unknownTasksAre404() throws Exception {
            send(get(BASE + "/" + UUID.randomUUID()), manager).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        }
    }

    // ---------------------------------------------------------------- helpers

    private String pendingFreeze(TestUser maker, String branch) throws Exception {
        String response = send(post(BASE), maker, freeze(UUID.randomUUID(), branch)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private List<String> outbox(String taskId) {
        return jdbc.queryForList("select event_type from outbox_events where aggregate_id = ?::uuid order by created_at, id",
                String.class, taskId);
    }

    private static String freeze(UUID entityId, String branch) {
        return freezeWith("ACCOUNT_FREEZE", branch, entityId.toString());
    }

    private static String freezeWith(String policy, String branch, String entityId) {
        return """
                {"policyCode":"%s","entityType":"ACCOUNT","entityId":%s,"action":"FREEZE","branchCode":"%s","summary":"suspected fraud"}"""
                .formatted(policy, entityId.isEmpty() ? "null" : "\"" + entityId + "\"", branch);
    }

    private static String transfer(String amount, String currency, String ignored) {
        return """
                {"policyCode":"HIGH_VALUE_TRANSFER","entityType":"TRANSACTION","entityId":"%s","action":"POST_TRANSACTION",\
                "branchCode":"BR001","amount":%s,"currency":%s}"""
                .formatted(UUID.randomUUID(), amount, currency == null ? "null" : "\"" + currency + "\"");
    }

    private static String policyBody(String threshold, boolean requiresChecker, boolean enabled) {
        return """
                {"description":"test","thresholdAmount":%s,"requiresChecker":%s,"enabled":%s}"""
                .formatted(threshold, requiresChecker, enabled);
    }

    private static String reason(String text) {
        return "{\"reason\":\"" + text + "\"}";
    }

    private ResultActions send(MockHttpServletRequestBuilder request, TestUser caller) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(caller)));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, TestUser caller, String json) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(caller))
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static MockHttpServletRequestBuilder get(String url) {
        return MockMvcRequestBuilders.get(url);
    }

    private static MockHttpServletRequestBuilder post(String url) {
        return MockMvcRequestBuilders.post(url);
    }

    private static MockHttpServletRequestBuilder put(String url) {
        return MockMvcRequestBuilders.put(url);
    }
}
