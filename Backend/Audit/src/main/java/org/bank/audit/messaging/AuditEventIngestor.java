package org.bank.audit.messaging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bank.audit.service.AuditService;
import org.bank.common.dto.enums.AuditActorType;
import org.bank.common.dto.request.RecordAuditEventRequest;
import org.bank.common.messaging.EventEnvelope;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Turns a domain event from Kafka into an audit record. The de-duplication row and the audit record are written in
 * one transaction, so a redelivered event is skipped and a failed append leaves no de-duplication row behind.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditEventIngestor {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final AuditService auditService;
    private final JdbcTemplate jdbc;
    private final JsonMapper jsonMapper;

    /** @return true when a record was appended, false when the event had already been ingested */
    @Transactional
    public boolean ingest(String topic, String message) {
        EventEnvelope event = jsonMapper.readValue(message, EventEnvelope.class);
        int inserted = jdbc.update(
                "insert into consumed_events (event_id, topic) values (?, ?) on conflict do nothing",
                event.eventId(), topic);
        if (inserted == 0) {
            log.debug("Event {} already ingested, skipping", event.eventId());
            return false;
        }
        auditService.record(toRequest(topic, event));
        return true;
    }

    private RecordAuditEventRequest toRequest(String topic, EventEnvelope event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", event.eventId().toString());
        JsonNode body = event.payload();
        if (body != null && body.isObject()) {
            payload.putAll(jsonMapper.convertValue(body, MAP_TYPE));
        } else if (body != null && !body.isNull()) {
            payload.put("value", jsonMapper.convertValue(body, Object.class));
        }
        UUID aggregateId = event.aggregateId();
        return new RecordAuditEventRequest(null, AuditActorType.SERVICE, event.eventType(), event.aggregateType(),
                aggregateId == null ? null : aggregateId.toString(), sourceServiceOf(topic), payload, null,
                event.correlationId());
    }

    /** {@code bank.account.v1} -> {@code account-service}. */
    static String sourceServiceOf(String topic) {
        String[] parts = topic.split("\\.");
        return (parts.length >= 2 ? parts[1] : topic) + "-service";
    }
}
