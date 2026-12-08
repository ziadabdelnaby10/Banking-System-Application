package org.bank.common.dto.response;

import org.bank.common.dto.enums.AuditActorType;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/** One entry of the append-only audit trail, with its position in the tamper-evidence hash chain. */
public record AuditLogResponse(
        Long id,
        UUID actorId,
        AuditActorType actorType,
        String action,
        String entityType,
        String entityId,
        Map<String, Object> payload,
        String ipAddress,
        String correlationId,
        String sourceService,
        OffsetDateTime createdAt,
        String prevHash,
        String recordHash,
        String branchCode
) {
}
