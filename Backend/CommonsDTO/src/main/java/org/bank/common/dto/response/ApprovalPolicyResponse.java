package org.bank.common.dto.response;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record ApprovalPolicyResponse(
        UUID id,
        String policyCode,
        String description,
        BigDecimal thresholdAmount,
        boolean requiresChecker,
        boolean enabled,
        OffsetDateTime updatedAt
) {
}
