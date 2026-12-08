package org.bank.common.dto.response;

import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.enums.ApprovalStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Full view of an approval task; {@code checkerId}, {@code reason} and {@code decidedAt} are set once it is decided. */
public record ApprovalTaskResponse(
        UUID id,
        String policyCode,
        ApprovalEntityType entityType,
        UUID entityId,
        ApprovalAction action,
        String branchCode,
        BigDecimal amount,
        String currency,
        String summary,
        UUID makerId,
        UUID checkerId,
        ApprovalStatus status,
        String reason,
        String correlationId,
        OffsetDateTime createdAt,
        OffsetDateTime decidedAt
) {
}
