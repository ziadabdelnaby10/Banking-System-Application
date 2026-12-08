package org.bank.account.messaging;

import com.jayway.jsonpath.JsonPath;
import org.bank.account.service.ApprovalGateway;
import org.bank.account.support.TestIdentity;
import org.bank.account.support.TestUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Approval decisions end to end through Kafka: applied once, redelivery harmless, a poison message does not block. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "bank.account.consumer.enabled=true",
        "bank.account.approval.enabled=true",
        "bank.account.consumer.replicas=1",
        "bank.account.consumer.partitions=1",
        "spring.kafka.consumer.auto-offset-reset=earliest"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApprovalDecisionConsumerIntegrationTest {

    private static final String TOPIC = "bank.approval.v1";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");
    @Container
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.8.0");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired KafkaTemplate<String, String> template;
    @MockitoBean ApprovalGateway gateway;

    private final TestIdentity identity = TestIdentity.get();

    @Test
    void anApprovedFreezeIsAppliedOnceAndItsOutboxRowCarriesTheChange() throws Exception {
        String accountId = openAccount();
        UUID taskId = UUID.randomUUID();
        when(gateway.submit(any())).thenReturn(taskId);
        mvc.perform(MockMvcRequestBuilders.post("/api/v1/accounts/" + accountId + "/freeze")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(TestUser.manager("BR001")))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Fraud review\"}"))
                .andExpect(status().isAccepted());

        String message = decision("approval.approved", taskId, accountId, "FREEZE", "APPROVED");
        template.send(TOPIC, taskId.toString(), message).get();
        template.send(TOPIC, taskId.toString(), message).get();

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(statusOf(accountId)).isEqualTo("FROZEN"));
        Thread.sleep(2_000);
        assertThat(outboxRows(accountId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select payload->>'toStatus' from outbox_events where aggregate_id = ?::uuid "
                + "and event_type = 'account.status-changed'", String.class, accountId)).isEqualTo("FROZEN");
        assertThat(jdbc.queryForObject("select payload->>'fromStatus' from outbox_events where aggregate_id = ?::uuid "
                + "and event_type = 'account.status-changed'", String.class, accountId)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("select payload->>'customerId' from outbox_events where aggregate_id = ?::uuid "
                + "and event_type = 'account.status-changed'", String.class, accountId)).isNotBlank();
    }

    @Test
    void aMalformedMessageDoesNotBlockTheNextDecision() throws Exception {
        String accountId = openAccount();
        UUID taskId = UUID.randomUUID();
        when(gateway.submit(any())).thenReturn(taskId);
        mvc.perform(MockMvcRequestBuilders.post("/api/v1/accounts/" + accountId + "/freeze")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(TestUser.manager("BR001")))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Fraud review\"}"))
                .andExpect(status().isAccepted());

        template.send(TOPIC, "poison", "this is not json").get();
        template.send(TOPIC, taskId.toString(), decision("approval.approved", taskId, accountId, "FREEZE", "APPROVED")).get();

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(statusOf(accountId)).isEqualTo("FROZEN"));
    }

    @Test
    void decisionsOtherThanApprovedLeaveTheAccountAlone() throws Exception {
        String accountId = openAccount();
        UUID taskId = UUID.randomUUID();
        when(gateway.submit(any())).thenReturn(taskId);
        mvc.perform(MockMvcRequestBuilders.post("/api/v1/accounts/" + accountId + "/freeze")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(TestUser.manager("BR001")))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Fraud review\"}"))
                .andExpect(status().isAccepted());

        template.send(TOPIC, taskId.toString(), decision("approval.rejected", taskId, accountId, "FREEZE", "REJECTED")).get();

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "select state from account_status_requests where approval_task_id = ?::uuid", String.class,
                taskId.toString())).isEqualTo("REJECTED"));
        assertThat(statusOf(accountId)).isEqualTo("ACTIVE");
        assertThat(outboxRows(accountId)).isZero();
    }

    private static String decision(String eventType, UUID taskId, String accountId, String action, String status) {
        return """
                {"eventId":"%s","eventType":"%s","aggregateType":"APPROVAL","aggregateId":"%s",
                 "occurredAt":"2026-01-01T10:00:00Z","correlationId":"corr-it","schemaVersion":1,
                 "payload":{"approvalId":"%s","entityType":"ACCOUNT","entityId":"%s","action":"%s","status":"%s",
                            "makerId":"%s","actorId":"%s","reason":"decided"}}
                """.formatted(UUID.randomUUID(), eventType, taskId, taskId, accountId, action, status,
                UUID.randomUUID(), UUID.randomUUID());
    }

    private int outboxRows(String accountId) {
        Integer n = jdbc.queryForObject("select count(*) from outbox_events where aggregate_id = ?::uuid "
                + "and event_type = 'account.status-changed'", Integer.class, accountId);
        return n == null ? 0 : n;
    }

    private String statusOf(String accountId) {
        return jdbc.queryForObject("select status from accounts where id = ?::uuid", String.class, accountId);
    }

    private String openAccount() throws Exception {
        String body = "{\"customerId\":\"" + UUID.randomUUID() + "\",\"productCode\":\"SAVINGS_STD\",\"currency\":\"EGP\","
                + "\"branchCode\":\"BR001\"}";
        String json = mvc.perform(MockMvcRequestBuilders.post("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(TestUser.teller("BR001")))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.id");
    }
}
