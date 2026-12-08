package org.bank.common.messaging;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Testcontainers
class OutboxRelayTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private JdbcTemplate jdbc;
    private KafkaTemplate<String, String> kafka;
    private OutboxRelay relay;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("drop table if exists outbox_events");
        jdbc.execute("""
                create table outbox_events (
                    id uuid primary key,
                    aggregate_type varchar(50) not null,
                    aggregate_id uuid not null,
                    event_type varchar(100) not null,
                    payload jsonb not null,
                    correlation_id varchar(64),
                    created_at timestamptz not null default now(),
                    published_at timestamptz)
                """);
        kafka = mock(KafkaTemplate.class);
        relay = new OutboxRelay(jdbc, new TransactionTemplate(new DataSourceTransactionManager(dataSource)), kafka,
                jsonMapper, new OutboxRelayProperties(true, "bank.test.v1", 10, Duration.ofSeconds(1),
                Duration.ofSeconds(2)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesRowsInOrderAndMarksThemPublished() throws Exception {
        UUID aggregateId = UUID.randomUUID();
        UUID first = insert(aggregateId, "account.opened", "{\"accountNo\":\"A1\"}", "2026-01-01T10:00:00Z");
        insert(aggregateId, "account.status-changed", "{\"toStatus\":\"FROZEN\"}", "2026-01-01T10:00:01Z");
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        assertEquals(2, relay.publishBatch());

        ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka, times(2)).send(sent.capture());
        List<ProducerRecord<String, String>> records = sent.getAllValues();
        assertEquals("bank.test.v1", records.get(0).topic());
        assertEquals(aggregateId.toString(), records.get(0).key());
        JsonNode body = jsonMapper.readTree(records.get(0).value());
        assertEquals(first.toString(), body.get("eventId").asString());
        assertEquals("account.opened", body.get("eventType").asString());
        assertEquals("A1", body.get("payload").get("accountNo").asString());
        assertEquals("account.status-changed", jsonMapper.readTree(records.get(1).value()).get("eventType").asString());
        assertEquals(0, count("published_at is null"));
        assertEquals(0, relay.publishBatch());
    }

    @Test
    void theBacklogGaugesReportPendingRowsAndTheAgeOfTheOldest() {
        io.micrometer.core.instrument.simple.SimpleMeterRegistry registry =
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        new OutboxMetrics(jdbc, registry);
        assertEquals(0.0, registry.get(OutboxMetrics.PENDING).gauge().value());
        assertEquals(0.0, registry.get(OutboxMetrics.OLDEST_AGE).gauge().value());

        insert(UUID.randomUUID(), "account.opened", "{}", "2026-01-01T10:00:00Z");
        insert(UUID.randomUUID(), "account.opened", "{}", "2026-01-01T10:00:01Z");

        assertEquals(2.0, registry.get(OutboxMetrics.PENDING).gauge().value());
        org.junit.jupiter.api.Assertions.assertTrue(registry.get(OutboxMetrics.OLDEST_AGE).gauge().value() > 60);
    }

    @Test
    @SuppressWarnings("unchecked")
    void failedSendLeavesRowsUnpublishedAndStopsTheBatch() {
        UUID aggregateId = UUID.randomUUID();
        insert(aggregateId, "account.opened", "{}", "2026-01-01T10:00:00Z");
        insert(aggregateId, "account.status-changed", "{}", "2026-01-01T10:00:01Z");
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        assertEquals(0, relay.publishBatch());

        verify(kafka, times(1)).send(any(ProducerRecord.class));
        assertEquals(2, count("published_at is null"));
        assertNotNull(jdbc);
    }

    @Test
    @SuppressWarnings("unchecked")
    void routesAnAggregateToItsOwnTopicAndScrubsItsPayloadAfterTheAck() throws Exception {
        OutboxRelay routed = new OutboxRelay(jdbc, new TransactionTemplate(new DataSourceTransactionManager(
                new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()))),
                kafka, jsonMapper, new OutboxRelayProperties(true, "bank.test.v1", 10, Duration.ofSeconds(1),
                Duration.ofSeconds(2), java.util.Map.of("MFA", "bank.secret.v1"), java.util.Set.of("MFA")));
        UUID aggregateId = UUID.randomUUID();
        jdbc.update("insert into outbox_events (id, aggregate_type, aggregate_id, event_type, payload) "
                + "values (?, 'MFA', ?, 'identity.mfa-code-issued', '{\"code\":\"123456\"}'::jsonb)", UUID.randomUUID(), aggregateId);
        insert(aggregateId, "account.opened", "{\"accountNo\":\"A9\"}", "2026-01-01T10:00:00Z");
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        assertEquals(2, routed.publishBatch());

        ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka, times(2)).send(sent.capture());
        for (ProducerRecord<String, String> record : sent.getAllValues()) {
            if (record.value().contains("identity.mfa-code-issued")) {
                assertEquals("bank.secret.v1", record.topic());
                assertEquals("123456", jsonMapper.readTree(record.value()).get("payload").get("code").asString());
            } else {
                assertEquals("bank.test.v1", record.topic());
            }
        }
        assertEquals(0, count("published_at is null"));
        assertEquals(1, count("aggregate_type = 'MFA' and payload::text = '{}'"));
        assertEquals(1, count("aggregate_type = 'ACCOUNT' and payload->>'accountNo' = 'A9'"));
    }

    private UUID insert(UUID aggregateId, String eventType, String payload, String createdAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into outbox_events (id, aggregate_type, aggregate_id, event_type, payload, created_at) "
                + "values (?, 'ACCOUNT', ?, ?, ?::jsonb, ?::timestamptz)", id, aggregateId, eventType, payload,
                createdAt);
        return id;
    }

    private int count(String where) {
        Integer n = jdbc.queryForObject("select count(*) from outbox_events where " + where, Integer.class);
        return n == null ? 0 : n;
    }
}
