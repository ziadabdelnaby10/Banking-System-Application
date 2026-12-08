package org.bank.audit.messaging;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.bank.audit.support.TestIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Kafka listener end to end: topic creation, ingestion, redelivery, and dead-lettering of a poison message. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "bank.audit.consumer.enabled=true",
        "bank.audit.consumer.topics=bank.account.v1",
        "bank.audit.consumer.replicas=1",
        "bank.audit.consumer.partitions=1",
        "spring.kafka.consumer.auto-offset-reset=earliest"})
@ActiveProfiles("test")
class AuditKafkaListenerIntegrationTest {

    private static final String TOPIC = "bank.account.v1";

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

    @Test
    void anEventIsRecordedOnceEvenWhenDeliveredTwice() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        String message = envelope(eventId, accountId);

        template.send(TOPIC, accountId.toString(), message).get();
        template.send(TOPIC, accountId.toString(), message).get();

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(auditRows(accountId)).isEqualTo(1));
        // Give the duplicate time to be processed (and skipped) before asserting nothing more was written.
        Thread.sleep(2_000);
        assertThat(auditRows(accountId)).isEqualTo(1);
    }

    @Test
    void aPoisonMessageIsParkedOnTheDeadLetterTopic() throws Exception {
        template.send(TOPIC, "poison", "this is not json").get();

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-check-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(java.util.List.of(TOPIC + ".DLT"));
            long deadline = System.currentTimeMillis() + 60_000;
            ConsumerRecord<String, String> parked = null;
            while (parked == null && System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    parked = record;
                }
            }
            assertThat(parked).as("poison message dead-lettered").isNotNull();
            assertThat(parked.value()).isEqualTo("this is not json");
        }
    }

    private int auditRows(UUID accountId) {
        Integer n = jdbc.queryForObject("select count(*) from audit_logs where entity_id = ?", Integer.class,
                accountId.toString());
        return n == null ? 0 : n;
    }

    private static String envelope(UUID eventId, UUID accountId) {
        return """
                {"eventId":"%s","eventType":"account.opened","aggregateType":"ACCOUNT","aggregateId":"%s",
                 "occurredAt":"2026-01-01T10:00:00Z","correlationId":"corr-it","schemaVersion":1,
                 "payload":{"accountNo":"A1"}}
                """.formatted(eventId, accountId);
    }
}
