package org.bank.common.dto.response;

import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.enums.ApprovalStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** List row of the checker inbox / task search. */
public record ApprovalTaskSummaryResponse(
        UUID id,
        String policyCode,
        ApprovalEntityType entityType,
        UUID entityId,
        ApprovalAction action,
        String branchCode,
        BigDecimal amount,
        String currency,
        UUID makerId,
        ApprovalStatus status,
        OffsetDateTime createdAt,
        OffsetDateTime decidedAt
) {
}
