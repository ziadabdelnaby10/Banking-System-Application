package org.bank.identity.service;

import lombok.RequiredArgsConstructor;
import org.bank.common.security.correlation.CorrelationIds;
import org.bank.identity.model.OutboxEvent;
import org.bank.identity.repository.OutboxEventRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Writes Identity domain events to the outbox in the caller's transaction. Payloads never carry passwords, tokens or
 * MFA codes (events are consumed by Audit and must stay free of secrets).
 */
@Component
@RequiredArgsConstructor
public class OutboxRecorder {

    public static final String USER_AGGREGATE = "USER";

    private final OutboxEventRepository outboxEvents;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    @Transactional
    public void record(String aggregateType, UUID aggregateId, String eventType, Object payload) {
        outboxEvents.save(OutboxEvent.create(aggregateType, aggregateId, eventType,
                jsonMapper.writeValueAsString(payload), CorrelationIds.current(), OffsetDateTime.now(clock)));
    }

    /** Stable aggregate id for attempts against usernames that do not exist, so their events stay ordered per name. */
    public static UUID aggregateIdForUnknownUser(String username) {
        return UUID.nameUUIDFromBytes(("unknown-user:" + (username == null ? "" : username.toLowerCase()))
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
