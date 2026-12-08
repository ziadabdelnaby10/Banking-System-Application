package org.bank.audit.messaging;

import org.bank.audit.support.TestIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Event ingestion: mapping, de-duplication by event id, and rollback on a bad message. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@ActiveProfiles("test")
class AuditEventIngestorIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void identityPublicKeys(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
    }

    @Autowired AuditEventIngestor ingestor;
    @Autowired JdbcTemplate jdbc;

    @Test
    void anEventBecomesOneAuditRecordAndRedeliveryIsIgnored() {
        UUID eventId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        String message = envelope(eventId, "account.status-changed", "ACCOUNT", accountId,
                "{\"toStatus\":\"FROZEN\",\"nationalId\":\"29801010101010\"}");

        assertThat(ingestor.ingest("bank.account.v1", message)).isTrue();
        assertThat(ingestor.ingest("bank.account.v1", message)).isFalse();

        Map<String, Object> row = jdbc.queryForMap(
                "select action, entity_type, entity_id, source_service, correlation_id, actor_type, payload_json::text as payload "
                        + "from audit_logs where entity_id = ?", accountId.toString());
        assertThat(row).containsEntry("action", "account.status-changed")
                .containsEntry("entity_type", "ACCOUNT")
                .containsEntry("source_service", "account-service")
                .containsEntry("correlation_id", "corr-1")
                .containsEntry("actor_type", "SERVICE");
        assertThat((String) row.get("payload")).contains(eventId.toString()).contains("FROZEN")
                .doesNotContain("29801010101010");
        assertThat(jdbc.queryForObject("select count(*) from consumed_events where event_id = ?", Integer.class,
                eventId)).isEqualTo(1);
    }

    @Test
    void aBadMessageLeavesNoTrace() {
        UUID eventId = UUID.randomUUID();
        // Oversized entity type fails the audit insert after the de-duplication row was written.
        String invalid = envelope(eventId, "account.opened", "X".repeat(100), UUID.randomUUID(), "{}");

        assertThatThrownBy(() -> ingestor.ingest("bank.account.v1", invalid)).isInstanceOf(Exception.class);
        assertThat(jdbc.queryForObject("select count(*) from consumed_events where event_id = ?", Integer.class,
                eventId)).isZero();
    }

    private static String envelope(UUID eventId, String eventType, String aggregateType, UUID aggregateId,
                                   String payload) {
        return """
                {"eventId":"%s","eventType":"%s","aggregateType":"%s","aggregateId":"%s",
                 "occurredAt":"2026-01-01T10:00:00Z","correlationId":"corr-1","schemaVersion":1,"payload":%s}
                """.formatted(eventId, eventType, aggregateType, aggregateId, payload);
    }
}
