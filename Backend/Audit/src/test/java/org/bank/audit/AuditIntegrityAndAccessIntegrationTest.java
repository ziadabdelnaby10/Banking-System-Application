package org.bank.audit;

import io.micrometer.core.instrument.MeterRegistry;
import org.bank.audit.service.AuditCheckpointService;
import org.bank.audit.service.AuditIntegrityJob;
import org.bank.audit.support.TestIdentity;
import org.bank.audit.support.TestUser;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** AU3/AU9 signed checkpoints with a scheduled verify, and AU7 branch scoping and IP masking, on a real PostgreSQL. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "bank.audit.integrity.signing-key=test-signing-key-change-me",
        "bank.audit.integrity.initial-delay=1h",
        "bank.audit.access.branch-scope=true",
        "bank.audit.access.mask-ip=true"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuditIntegrityAndAccessIntegrationTest {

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
    @Autowired AuditCheckpointService checkpoints;
    @Autowired AuditIntegrityJob job;
    @Autowired MeterRegistry metrics;

    private final TestIdentity identity = TestIdentity.get();
    private final TestUser admin = TestUser.admin();
    private final TestUser auditor = TestUser.auditor();

    /** Branch-bound viewers: one plain, one allowed to see sensitive fields. */
    private final TestUser branchViewer = new TestUser(UUID.randomUUID(), "viewer-BR001", "BR001", Set.of("MANAGER"),
            Set.of("AUDIT_VIEW"));
    private final TestUser sensitiveViewer = new TestUser(UUID.randomUUID(), "sensitive-BR001", "BR001", Set.of("MANAGER"),
            Set.of("AUDIT_VIEW", "AUDIT_VIEW_SENSITIVE"));

    @BeforeEach
    void emptyTrail() {
        // Tests below forge and delete rows; start each from an empty trail (triggers are the only thing stopping this).
        withTriggersOff(() -> {
            jdbc.update("delete from audit_checkpoints");
            jdbc.update("delete from audit_logs");
        });
    }

    @Nested
    class Checkpoints {

        @Test
        void aCheckpointIsWrittenOnlyWhenTheChainHasGrown() throws Exception {
            assertThat(checkpoints.checkpoint()).isEmpty();

            record(admin, "account.opened", null);
            assertThat(checkpoints.checkpoint()).isPresent();
            assertThat(checkpoints.checkpoint()).isEmpty();

            record(admin, "account.closed", null);
            assertThat(checkpoints.checkpoint()).isPresent();
            assertThat(jdbc.queryForObject("select count(*) from audit_checkpoints", Integer.class)).isEqualTo(2);

            send(MockMvcRequestBuilders.get(BASE + "/verify/checkpoints"), auditor).andExpect(status().isOk())
                    .andExpect(jsonPath("$.valid").value(true)).andExpect(jsonPath("$.checked").value(2));
            assertThat(job.runVerification()).isTrue();
            assertThat(metrics.get("audit.integrity.broken").gauge().value()).isZero();
        }

        @Test
        void deletingTheNewestRecordsIsCaughtEvenThoughTheChainStillLinks() throws Exception {
            record(admin, "account.opened", null);
            record(admin, "account.closed", null);
            checkpoints.checkpoint();
            record(admin, "account.frozen", null);
            checkpoints.checkpoint();
            Long newest = jdbc.queryForObject("select max(id) from audit_logs", Long.class);

            withTriggersOff(() -> jdbc.update("delete from audit_logs where id = ?", newest));

            // What the chain alone cannot see: the remaining records still link to each other.
            send(MockMvcRequestBuilders.get(BASE + "/verify"), auditor).andExpect(jsonPath("$.valid").value(true));
            send(MockMvcRequestBuilders.get(BASE + "/verify/checkpoints"), auditor).andExpect(status().isOk())
                    .andExpect(jsonPath("$.valid").value(false))
                    .andExpect(jsonPath("$.problem").value(startsWith("The record the checkpoint points to no longer exists")));
            assertThat(job.runVerification()).isFalse();
            assertThat(metrics.get("audit.integrity.broken").gauge().value()).isEqualTo(1.0);
        }

        @Test
        void aForgedCheckpointDoesNotVerifyWithoutTheKey() throws Exception {
            record(admin, "account.opened", null);
            checkpoints.checkpoint();

            withTriggersOff(() -> jdbc.update("update audit_checkpoints set signature = repeat('a', 64)"));

            send(MockMvcRequestBuilders.get(BASE + "/verify/checkpoints"), auditor)
                    .andExpect(jsonPath("$.valid").value(false))
                    .andExpect(jsonPath("$.problem").value(startsWith("The checkpoint signature is not valid")));
        }

        @Test
        void checkpointsCannotBeChangedWithoutSwitchingTheTriggerOff() {
            record(admin, "account.opened", null);
            checkpoints.checkpoint();

            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class,
                    () -> jdbc.update("delete from audit_checkpoints"));
        }
    }

    @Nested
    class Access {

        @Test
        void aBranchBoundViewerSeesOnlyTheirOwnBranch() throws Exception {
            record(admin, "account.opened", "BR001");
            record(admin, "account.opened", "BR002");
            record(admin, "user.logged-in", null);
            Long other = jdbc.queryForObject("select id from audit_logs where branch_code = 'BR002'", Long.class);

            send(MockMvcRequestBuilders.get(BASE + "/events"), branchViewer).andExpect(status().isOk())
                    .andExpect(jsonPath("$.content", hasSize(1)))
                    .andExpect(jsonPath("$.content[0].branchCode").value("BR001"));
            send(MockMvcRequestBuilders.get(BASE + "/events/" + other), branchViewer).andExpect(status().isNotFound());

            send(MockMvcRequestBuilders.get(BASE + "/events"), auditor).andExpect(jsonPath("$.content", hasSize(3)));
            send(MockMvcRequestBuilders.get(BASE + "/events/" + other), auditor).andExpect(status().isOk());
        }

        @Test
        void theIpAddressIsMaskedUnlessTheCallerMaySeeSensitiveFields() throws Exception {
            record(admin, "account.opened", "BR001");

            send(MockMvcRequestBuilders.get(BASE + "/events"), branchViewer)
                    .andExpect(jsonPath("$.content[0].ipAddress").value("10.0.0.*"));
            send(MockMvcRequestBuilders.get(BASE + "/events"), sensitiveViewer)
                    .andExpect(jsonPath("$.content[0].ipAddress").value("10.0.0.7"));
        }
    }

    private void withTriggersOff(Runnable work) {
        String[] triggers = {"audit_logs_append_only", "audit_checkpoints_append_only"};
        String[] tables = {"audit_logs", "audit_checkpoints"};
        for (int i = 0; i < triggers.length; i++) {
            jdbc.execute("alter table " + tables[i] + " disable trigger " + triggers[i]);
        }
        try {
            work.run();
        } finally {
            for (int i = 0; i < triggers.length; i++) {
                jdbc.execute("alter table " + tables[i] + " enable trigger " + triggers[i]);
            }
        }
    }

    private void record(TestUser caller, String action, String branch) {
        String payload = branch == null ? "{}" : "{\"branchCode\":\"" + branch + "\"}";
        try {
            send(MockMvcRequestBuilders.post(BASE + "/events"), caller, """
                    {"actorType":"USER","actorId":"%s","action":"%s","entityType":"ACCOUNT","entityId":"%s",
                     "sourceService":"test-service","payload":%s,"ipAddress":"10.0.0.7"}
                    """.formatted(UUID.randomUUID(), action, UUID.randomUUID(), payload)).andExpect(status().isCreated());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               TestUser caller) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(caller)));
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               TestUser caller, String body) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(caller))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
