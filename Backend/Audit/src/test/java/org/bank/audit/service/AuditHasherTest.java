package org.bank.audit.service;

import org.bank.audit.model.AuditLog;
import org.bank.common.dto.enums.AuditActorType;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AuditHasherTest {

    private final AuditHasher hasher = new AuditHasher();
    private final PayloadCodec codec = new PayloadCodec();
    private final OffsetDateTime at = OffsetDateTime.parse("2026-11-29T10:15:30.123456Z");

    private AuditLog.AuditLogBuilder record() {
        return AuditLog.builder().actorType(AuditActorType.USER).action("account.status-changed")
                .entityType("ACCOUNT").entityId("42").correlationId("c-1").sourceService("account-service")
                .createdAt(at).prevHash(AuditHasher.GENESIS_HASH);
    }

    @Test
    void hashIsDeterministicAndHex() {
        String hash = hasher.hash(record().build(), "{}");

        assertThat(hash).hasSize(64).matches("[0-9a-f]+").isEqualTo(hasher.hash(record().build(), "{}"));
    }

    @Test
    void anyChangedFieldChangesTheHash() {
        String base = hasher.hash(record().build(), "{}");

        assertThat(hasher.hash(record().action("account.closed").build(), "{}")).isNotEqualTo(base);
        assertThat(hasher.hash(record().prevHash("1".repeat(64)).build(), "{}")).isNotEqualTo(base);
        assertThat(hasher.hash(record().build(), "{\"a\":1}")).isNotEqualTo(base);
    }

    @Test
    void fieldBoundariesCannotBeShifted() {
        String first = hasher.hash(record().entityType("AB").entityId("C").build(), "{}");
        String second = hasher.hash(record().entityType("A").entityId("BC").build(), "{}");

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void canonicalPayloadIgnoresKeyOrderAndFormatting() {
        Map<String, Object> one = new LinkedHashMap<>();
        one.put("b", 2);
        one.put("a", Map.of("y", 1, "x", 2));
        Map<String, Object> two = new LinkedHashMap<>();
        two.put("a", Map.of("x", 2, "y", 1));
        two.put("b", 2);

        assertThat(codec.toCanonical(one)).isEqualTo(codec.toCanonical(two));
        assertThat(codec.normalise("{ \"b\": 2,  \"a\": {\"x\":2, \"y\":1} }")).isEqualTo(codec.toCanonical(one));
    }
}
