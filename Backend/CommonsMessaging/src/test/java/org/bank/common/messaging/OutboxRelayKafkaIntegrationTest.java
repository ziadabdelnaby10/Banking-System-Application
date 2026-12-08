package org.bank.common.messaging;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The relay against a real broker: topic, key, headers, envelope, ordering and the published marker. */
@Testcontainers(disabledWithoutDocker = true)
class OutboxRelayKafkaIntegrationTest {

    private static final String TOPIC = "bank.test.v1";

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");
    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.8.0");

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void rowsReachTheTopicInOrderWithTheContractShape() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(), POSTGRES.getPassword());
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("""
                create table outbox_events (
                    id uuid primary key, aggregate_type varchar(50) not null, aggregate_id uuid not null,
                    event_type varchar(100) not null, payload jsonb not null, correlation_id varchar(64),
                    created_at timestamptz not null default now(), published_at timestamptz)
                """);
        UUID aggregateId = UUID.randomUUID();
        UUID first = insert(jdbc, aggregateId, "account.opened", "{\"accountNo\":\"A1\"}", "2026-01-01T10:00:00Z");
        UUID second = insert(jdbc, aggregateId, "account.status-changed", "{\"toStatus\":\"FROZEN\"}",
                "2026-01-01T10:00:01Z");

        KafkaTemplate<String, String> template = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.ACKS_CONFIG, "all")));
        OutboxRelay relay = new OutboxRelay(jdbc, new TransactionTemplate(new DataSourceTransactionManager(dataSource)),
                template, jsonMapper, new OutboxRelayProperties(true, TOPIC, 10, Duration.ofSeconds(1),
                Duration.ofSeconds(15)));

        assertEquals(2, relay.publishBatch());
        assertEquals(0, relay.publishBatch());

        List<ConsumerRecord<String, String>> records = consume(2);
        assertEquals(2, records.size());
        assertEquals(aggregateId.toString(), records.get(0).key());
        assertEquals("account.opened", header(records.get(0), EventEnvelope.HEADER_EVENT_TYPE));
        assertEquals("corr-1", header(records.get(0), EventEnvelope.HEADER_CORRELATION_ID));
        JsonNode firstBody = jsonMapper.readTree(records.get(0).value());
        assertEquals(first.toString(), firstBody.get("eventId").asString());
        assertEquals(1, firstBody.get("schemaVersion").asInt());
        assertEquals("A1", firstBody.get("payload").get("accountNo").asString());
        assertEquals(second.toString(), jsonMapper.readTree(records.get(1).value()).get("eventId").asString());
        assertEquals(0, count(jdbc));
        template.destroy();
    }

    private List<ConsumerRecord<String, String>> consume(int expected) {
        List<ConsumerRecord<String, String>> records = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "relay-it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of(TOPIC));
            long deadline = System.currentTimeMillis() + 30_000;
            while (records.size() < expected && System.currentTimeMillis() < deadline) {
                consumer.poll(Duration.ofMillis(500)).forEach(records::add);
            }
        }
        return records;
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }

    private static UUID insert(JdbcTemplate jdbc, UUID aggregateId, String type, String payload, String createdAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into outbox_events (id, aggregate_type, aggregate_id, event_type, payload, correlation_id, "
                + "created_at) values (?, 'ACCOUNT', ?, ?, ?::jsonb, 'corr-1', ?::timestamptz)", id, aggregateId, type,
                payload, createdAt);
        return id;
    }

    private static int count(JdbcTemplate jdbc) {
        Integer n = jdbc.queryForObject("select count(*) from outbox_events where published_at is null", Integer.class);
        return n == null ? 0 : n;
    }
}
