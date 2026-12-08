package org.bank.notification.messaging;

import org.bank.notification.support.TestIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Event consumption end to end: a Kafka message queues one notification, and redelivery does not queue another. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "bank.notification.events.enabled=true",
        "bank.notification.events.recipient=ops@bank.test",
        "bank.notification.events.topics=bank.approval.v1,bank.identity.mfa.v1,bank.account.v1",
        "bank.notification.events.replicas=1",
        "bank.notification.events.partitions=1",
        "spring.kafka.consumer.auto-offset-reset=earliest"})
@ActiveProfiles("test")
class NotificationEventConsumerIntegrationTest {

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

    @Autowired KafkaTemplate<String, String> template;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean JavaMailSender mailSender;
    @MockitoBean org.bank.notification.client.CustomerContactGateway contacts;

    @Test
    void anAccountEventIsMailedToTheCustomerAddressFromTheContactLookup() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        org.mockito.Mockito.when(contacts.find(customerId)).thenReturn(java.util.Optional.of(
                new org.bank.common.dto.response.CustomerContactResponse(customerId, "C-1", "Test Customer",
                        org.bank.common.dto.enums.CustomerStatus.ACTIVE, "BR001", "customer@bank.test", null)));
        String message = """
                {"eventId":"%s","eventType":"account.opened","aggregateType":"Account","aggregateId":"%s",
                 "occurredAt":"2026-01-01T10:00:00Z","correlationId":"corr-acc","schemaVersion":1,
                 "payload":{"accountId":"%s","accountNo":"A-100","customerId":"%s","branchCode":"BR001"}}
                """.formatted(eventId, accountId, accountId, customerId);

        template.send("bank.account.v1", accountId.toString(), message).get();

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(rows(eventId)).isEqualTo(1));
        assertThat(jdbc.queryForObject("select recipient from notifications where external_id = ?", String.class,
                "evt:" + eventId)).isEqualTo("customer@bank.test");
        assertThat(jdbc.queryForObject("select template_code from notifications where external_id = ?", String.class,
                "evt:" + eventId)).isEqualTo("ACCOUNT_OPENED");
    }

    @Test
    void aDecisionEventQueuesOneAlertEvenWhenDeliveredTwice() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        String message = """
                {"eventId":"%s","eventType":"approval.approved","aggregateType":"APPROVAL","aggregateId":"%s",
                 "occurredAt":"2026-01-01T10:00:00Z","correlationId":"corr-it","schemaVersion":1,
                 "payload":{"approvalId":"%s"}}
                """.formatted(eventId, approvalId, approvalId);

        template.send(TOPIC, approvalId.toString(), message).get();
        template.send(TOPIC, approvalId.toString(), message).get();

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(rows(eventId)).isEqualTo(1));
        Thread.sleep(2_000);
        assertThat(rows(eventId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select template_code from notifications where external_id = ?",
                String.class, "evt:" + eventId)).isEqualTo("APPROVAL_DECISION");
    }

    @Test
    void anMfaCodeEventIsMailedToTheUserAddressOnceEvenWhenDeliveredTwice() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        String message = """
                {"eventId":"%s","eventType":"identity.mfa-code-issued","aggregateType":"MFA","aggregateId":"%s",
                 "occurredAt":"2026-01-01T10:00:00Z","correlationId":"corr-mfa","schemaVersion":1,
                 "payload":{"userId":"%s","email":"teller@bank.test","code":"654321","minutes":5,
                            "expiresAt":"2999-01-01T00:00:00Z"}}
                """.formatted(eventId, userId, userId);

        template.send("bank.identity.mfa.v1", userId.toString(), message).get();
        template.send("bank.identity.mfa.v1", userId.toString(), message).get();

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(rows(eventId)).isEqualTo(1));
        Thread.sleep(2_000);
        assertThat(rows(eventId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select recipient from notifications where external_id = ?",
                String.class, "evt:" + eventId)).isEqualTo("teller@bank.test");
    }

    private int rows(UUID eventId) {
        Integer n = jdbc.queryForObject("select count(*) from notifications where external_id = ?", Integer.class,
                "evt:" + eventId);
        return n == null ? 0 : n;
    }
}
