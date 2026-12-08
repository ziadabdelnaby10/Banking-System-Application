package org.bank.common.messaging;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Publishes unpublished {@code outbox_events} rows to Kafka (at-least-once). Each poll locks a batch with
 * {@code FOR UPDATE SKIP LOCKED} (safe with several instances), sends rows in creation order, waits for the broker
 * ack, and marks only acknowledged rows as published. The first failure stops the batch so ordering is kept and the
 * remaining rows are retried on the next poll.
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private static final String SELECT_UNPUBLISHED = """
            select id, aggregate_type, aggregate_id, event_type, payload::text as payload, correlation_id, created_at
            from outbox_events
            where published_at is null
            order by created_at, id
            limit ?
            for update skip locked
            """;
    private static final String MARK_PUBLISHED = "update outbox_events set published_at = now() where id = ?";
    private static final String MARK_PUBLISHED_AND_SCRUB =
            "update outbox_events set published_at = now(), payload = '{}' where id = ?";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper jsonMapper;
    private final OutboxRelayProperties properties;

    public OutboxRelay(JdbcTemplate jdbc, TransactionTemplate transactions, KafkaTemplate<String, String> kafka,
                       JsonMapper jsonMapper, OutboxRelayProperties properties) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.kafka = kafka;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${bank.outbox.relay.poll-interval:PT1S}")
    public void poll() {
        try {
            publishBatch();
        } catch (RuntimeException e) {
            log.warn("Outbox relay poll failed; rows stay unpublished and are retried: {}", e.toString());
        }
    }

    /** Publishes one batch and returns how many rows were acknowledged by the broker. */
    public int publishBatch() {
        Integer published = transactions.execute(status -> {
            List<OutboxRow> rows = jdbc.query(SELECT_UNPUBLISHED, (rs, n) -> new OutboxRow(
                    rs.getObject("id", UUID.class), rs.getString("aggregate_type"),
                    rs.getObject("aggregate_id", UUID.class), rs.getString("event_type"), rs.getString("payload"),
                    rs.getString("correlation_id"), rs.getTimestamp("created_at")), properties.batchSize());
            List<OutboxRow> acknowledged = new ArrayList<>();
            for (OutboxRow row : rows) {
                try {
                    send(row);
                    acknowledged.add(row);
                } catch (Exception e) {
                    if (e instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                    log.warn("Could not publish outbox event {} ({}, correlationId={}); will retry: {}", row.id(),
                            row.eventType(), row.correlationId(), e.toString());
                    break;
                }
            }
            for (OutboxRow row : acknowledged) {
                boolean scrub = properties.ephemeralAggregates().contains(row.aggregateType());
                jdbc.update(scrub ? MARK_PUBLISHED_AND_SCRUB : MARK_PUBLISHED, row.id());
            }
            return acknowledged.size();
        });
        return published == null ? 0 : published;
    }

    private void send(OutboxRow row) throws Exception {
        JsonNode payload = jsonMapper.readTree(row.payload());
        Timestamp createdAt = row.createdAt();
        EventEnvelope envelope = new EventEnvelope(row.id(), row.eventType(), row.aggregateType(), row.aggregateId(),
                createdAt == null ? Instant.now() : createdAt.toInstant(), row.correlationId(),
                EventEnvelope.CURRENT_SCHEMA_VERSION, payload);
        ProducerRecord<String, String> record = new ProducerRecord<>(properties.topicFor(row.aggregateType()), null,
                String.valueOf(row.aggregateId()), jsonMapper.writeValueAsString(envelope));
        record.headers().add(EventEnvelope.HEADER_EVENT_TYPE, row.eventType().getBytes(StandardCharsets.UTF_8));
        if (row.correlationId() != null) {
            record.headers().add(EventEnvelope.HEADER_CORRELATION_ID,
                    row.correlationId().getBytes(StandardCharsets.UTF_8));
        }
        kafka.send(record).get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
    }

    private record OutboxRow(UUID id, String aggregateType, UUID aggregateId, String eventType, String payload,
                             String correlationId, Timestamp createdAt) {
    }
}
