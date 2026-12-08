package org.bank.common.messaging;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

/**
 * Message published to Kafka for every outbox row (see docs/contracts.md, "Events"). {@code eventId} is the outbox
 * row id and is stable across redeliveries, so consumers dedupe on it.
 */
public record EventEnvelope(
        UUID eventId,
        String eventType,
        String aggregateType,
        UUID aggregateId,
        Instant occurredAt,
        String correlationId,
        int schemaVersion,
        JsonNode payload) {

    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String HEADER_CORRELATION_ID = "correlation-id";
    public static final String HEADER_EVENT_TYPE = "event-type";
}
