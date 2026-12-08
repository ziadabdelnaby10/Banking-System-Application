package org.bank.audit.service;

import org.mapstruct.Named;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

/**
 * Converts payloads to and from their stored JSON text. The text is canonical (map keys sorted, no whitespace), so the
 * same payload always yields the same bytes. That matters because the hash chain is computed over this text and
 * PostgreSQL's jsonb may reformat what it stores: verification re-normalises what it reads back.
 */
@Component
public class PayloadCodec {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };

    // Private on purpose: exposing it as a bean would replace the web layer's mapper.
    private final JsonMapper mapper = JsonMapper.builder().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

    @Named("toCanonicalPayload")
    public String toCanonical(Map<String, Object> payload) {
        return mapper.writeValueAsString(payload == null ? Map.of() : payload);
    }

    @Named("readPayload")
    public Map<String, Object> read(String json) {
        return json == null || json.isBlank() ? Map.of() : mapper.readValue(json, MAP_TYPE);
    }

    /** Canonical form of stored JSON text, whatever formatting the database returned. */
    @Named("normalisePayload")
    public String normalise(String json) {
        return toCanonical(read(json));
    }
}
