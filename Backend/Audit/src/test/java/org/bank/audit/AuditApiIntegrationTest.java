package org.bank.audit;

import com.jayway.jsonpath.JsonPath;
import org.bank.audit.support.TestIdentity;
import org.bank.audit.support.TestUser;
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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end checks of the Audit service against a real PostgreSQL (Flyway schema, append-only triggers, advisory
 * lock), with requests authenticated by tokens in the format Identity issues. Skipped when Docker is unavailable.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuditApiIntegrationTest {

    private static final String BASE = "/api/v1/audit";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void identityPublicKeys(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private final TestIdentity identity = TestIdentity.get();
    private final TestUser admin = TestUser.admin();
    private final TestUser auditor = TestUser.auditor();

    @Nested
    class SecurityAndValidation {

        @Test
        void callersWithoutAValidTokenAreRejected() throws Exception {
            mvc.perform(MockMvcRequestBuilders.get(BASE + "/events")).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
            mvc.perform(MockMvcRequestBuilders.get(BASE + "/events")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.forgedTokenFor(admin)))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        void permissionsGateEachOperation() throws Exception {
            send(post(BASE + "/events"), auditor, event("account.opened", "1")).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            send(get(BASE + "/events"), TestUser.teller("BR001")).andExpect(status().isForbidden());
            send(get(BASE + "/verify"), TestUser.teller("BR001")).andExpect(status().isForbidden());
            send(get(BASE + "/events"), auditor).andExpect(status().isOk());
            send(get(BASE + "/verify"), auditor).andExpect(status().isOk());
        }

        @Test
        void invalidRequestsAreRejectedWithFieldViolations() throws Exception {
            send(post(BASE + "/events"), admin, "{}").andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            send(post(BASE + "/events"), admin, event("Account Opened", "1")).andExpect(status().isUnprocessableContent());
            send(post(BASE + "/events"), admin, eventWithIp("not-an-ip")).andExpect(status().isUnprocessableContent());
            send(get(BASE + "/events/0"), auditor).andExpect(status().isUnprocessableContent());
            send(get(BASE + "/verify?fromId=-1"), auditor).andExpect(status().isUnprocessableContent());
        }

        @Test
        void unsupportedSortPropertiesAreRejected() throws Exception {
            send(get(BASE + "/events?sort=payloadJson"), auditor).andExpect(status().isBadRequest());
        }
    }

    @Nested
    class Recording {

        @Test
        void recordIsStoredLinkedAndRetrievable() throws Exception {
            String entity = UUID.randomUUID().toString();

            String first = send(post(BASE + "/events"), admin, event("account.opened", entity))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", startsWith("http://localhost/api/v1/audit/events/")))
                    .andExpect(jsonPath("$.action").value("account.opened"))
                    .andExpect(jsonPath("$.recordHash").isNotEmpty())
                    .andReturn().getResponse().getContentAsString();
            String second = send(post(BASE + "/events"), admin, event("account.status-changed", entity))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

            assertThat((String) JsonPath.read(second, "$.prevHash")).isEqualTo(JsonPath.read(first, "$.recordHash"));
            Integer id = JsonPath.read(first, "$.id");
            send(get(BASE + "/events/" + id), auditor).andExpect(status().isOk())
                    .andExpect(jsonPath("$.entityId").value(entity));
            send(get(BASE + "/events/999999999"), auditor).andExpect(status().isNotFound());
            send(get(BASE + "/entities/ACCOUNT/" + entity + "/trail"), auditor).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(2))
                    .andExpect(jsonPath("$.content[0].action").value("account.status-changed"));
        }

        @Test
        void sensitivePayloadValuesAreRedactedBeforeStorage() throws Exception {
            String entity = UUID.randomUUID().toString();
            String body = """
                    {"actorType":"USER","action":"user.created","entityType":"USER","entityId":"%s",
                     "sourceService":"identity-service",
                     "payload":{"username":"mona","password":"Sup3r-secret!","profile":{"nationalId":"29801010101010"}}}
                    """.formatted(entity);

            send(post(BASE + "/events"), admin, body).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.payload.username").value("mona"))
                    .andExpect(jsonPath("$.payload.password").value("***"))
                    .andExpect(jsonPath("$.payload.profile.nationalId").value("***"));

            String stored = jdbc.queryForObject("select payload_json::text from audit_logs where entity_id = ?",
                    String.class, entity);
            assertThat(stored).doesNotContain("Sup3r-secret!").doesNotContain("29801010101010");
        }

        @Test
        void searchFiltersByActionAndSource() throws Exception {
            String entity = UUID.randomUUID().toString();
            send(post(BASE + "/events"), admin, event("ledger.batch-posted", entity)).andExpect(status().isCreated());

            send(get(BASE + "/events?action=ledger.batch-posted&entityId=" + entity + "&sourceService=test-service"), auditor)
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
            send(get(BASE + "/events?action=ledger.batch-posted&entityId=" + entity + "&sourceService=other"), auditor)
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        }
    }

    @Nested
    class Integrity {

        @Test
        void databaseRejectsUpdatesAndDeletes() throws Exception {
            String entity = UUID.randomUUID().toString();
            send(post(BASE + "/events"), admin, event("account.opened", entity)).andExpect(status().isCreated());

            assertThatThrownBy(() -> jdbc.update("update audit_logs set action = 'x' where entity_id = ?", entity))
                    .hasMessageContaining("append-only");
            assertThatThrownBy(() -> jdbc.update("delete from audit_logs where entity_id = ?", entity))
                    .hasMessageContaining("append-only");
            assertThatThrownBy(() -> jdbc.execute("truncate audit_logs")).hasMessageContaining("append-only");
        }

        @Test
        void concurrentAppendsKeepTheChainValid() throws Exception {
            ExecutorService pool = Executors.newFixedThreadPool(8);
            try {
                List<Callable<Object>> jobs = new ArrayList<>();
                for (int i = 0; i < 24; i++) {
                    String entity = UUID.randomUUID().toString();
                    jobs.add(() -> send(post(BASE + "/events"), admin, event("account.opened", entity))
                            .andExpect(status().isCreated()));
                }
                for (Future<Object> future : pool.invokeAll(jobs)) {
                    future.get();
                }
            } finally {
                pool.shutdownNow();
            }

            send(get(BASE + "/verify"), auditor).andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(true));
        }

        @Test
        void tamperingIsDetectedByVerification() throws Exception {
            String entity = UUID.randomUUID().toString();
            send(post(BASE + "/events"), admin, event("account.opened", entity)).andExpect(status().isCreated());
            Long id = jdbc.queryForObject("select id from audit_logs where entity_id = ?", Long.class, entity);
            send(post(BASE + "/events"), admin, event("account.closed", entity)).andExpect(status().isCreated());

            // An attacker with superuser rights switches the trigger off, edits a record, and switches it back on.
            jdbc.execute("alter table audit_logs disable trigger audit_logs_append_only");
            try {
                jdbc.update("update audit_logs set action = 'account.forged' where id = ?", id);
            } finally {
                jdbc.execute("alter table audit_logs enable trigger audit_logs_append_only");
            }

            send(get(BASE + "/verify"), auditor).andExpect(status().isOk())
                    .andExpect(jsonPath("$.valid").value(false))
                    .andExpect(jsonPath("$.firstBrokenId").value(id))
                    .andExpect(jsonPath("$.reason").value(startsWith("The record content")));
            // A range after the tampered record still verifies on its own.
            send(get(BASE + "/verify?fromId=" + (id + 1)), auditor).andExpect(status().isOk())
                    .andExpect(jsonPath("$.valid").value(true));

            // Undo the forgery so the other tests, which verify the whole chain, are not affected.
            jdbc.execute("alter table audit_logs disable trigger audit_logs_append_only");
            try {
                jdbc.update("update audit_logs set action = 'account.opened' where id = ?", id);
            } finally {
                jdbc.execute("alter table audit_logs enable trigger audit_logs_append_only");
            }
            send(get(BASE + "/verify"), auditor).andExpect(jsonPath("$.valid").value(true));
        }
    }

    // ---- helpers ----

    private static String event(String action, String entityId) {
        return """
                {"actorType":"USER","actorId":"%s","action":"%s","entityType":"ACCOUNT","entityId":"%s",
                 "sourceService":"test-service","payload":{"newStatus":"FROZEN","amount":12.5},"ipAddress":"10.0.0.7"}
                """.formatted(UUID.randomUUID(), action, entityId);
    }

    private static String eventWithIp(String ip) {
        return """
                {"actorType":"SYSTEM","action":"job.ran","entityType":"JOB","sourceService":"test-service","ipAddress":"%s"}
                """.formatted(ip);
    }

    private static MockHttpServletRequestBuilder get(String url) {
        return MockMvcRequestBuilders.get(url);
    }

    private static MockHttpServletRequestBuilder post(String url) {
        return MockMvcRequestBuilders.post(url);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, TestUser user) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(user)));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, TestUser user, String body) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(user))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
