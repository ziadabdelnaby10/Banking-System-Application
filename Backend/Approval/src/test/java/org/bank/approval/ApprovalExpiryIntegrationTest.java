package org.bank.approval;

import org.bank.approval.service.ApprovalExpiry;
import org.bank.approval.support.TestIdentity;
import org.bank.approval.support.TestUser;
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** AP3: an undecided task past its age limit is closed as EXPIRED and announced through the outbox. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"bank.approval.expiry.after=1h", "bank.approval.expiry.initial-delay=1h"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApprovalExpiryIntegrationTest {

    private static final String BASE = "/api/v1/approvals/tasks";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void identityPublicKeys(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApprovalExpiry expiry;

    private final TestIdentity identity = TestIdentity.get();

    @Test
    void onlyTasksOlderThanTheLimitExpire() throws Exception {
        UUID old = submit();
        UUID recent = submit();
        jdbc.update("update approvals set created_at = now() - interval '2 hours' where id = ?", old);

        assertThat(expiry.expireOverdue()).isEqualTo(1);

        assertThat(statusOf(old)).isEqualTo("EXPIRED");
        assertThat(statusOf(recent)).isEqualTo("PENDING");
        assertThat(eventsOf(old)).containsExactly("approval.created", "approval.expired");
        assertThat(jdbc.queryForObject("select reason from approvals where id = ?", String.class, old))
                .startsWith("Not decided within");
        assertThat(expiry.expireOverdue()).isZero();
    }

    @Test
    void anExpiredTaskCanNoLongerBeDecidedAndTheRecordCanBeSubmittedAgain() throws Exception {
        UUID entity = UUID.randomUUID();
        UUID task = submit(entity);
        jdbc.update("update approvals set created_at = now() - interval '2 hours' where id = ?", task);
        expiry.expireOverdue();

        mvc.perform(MockMvcRequestBuilders.post(BASE + "/" + task + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(TestUser.manager("BR001")))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Too late\"}"))
                .andExpect(status().isUnprocessableContent());
        submit(entity);
    }

    private UUID submit() throws Exception {
        return submit(UUID.randomUUID());
    }

    private UUID submit(UUID entity) throws Exception {
        String body = mvc.perform(MockMvcRequestBuilders.post(BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(TestUser.teller("BR001")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"policyCode":"ACCOUNT_FREEZE","entityType":"ACCOUNT","entityId":"%s","action":"FREEZE","branchCode":"BR001"}"""
                                .formatted(entity)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(com.jayway.jsonpath.JsonPath.read(body, "$.id"));
    }

    private String statusOf(UUID id) {
        return jdbc.queryForObject("select status from approvals where id = ?", String.class, id);
    }

    private List<String> eventsOf(UUID id) {
        return jdbc.queryForList("select event_type from outbox_events where aggregate_id = ? order by created_at, id",
                String.class, id);
    }
}
