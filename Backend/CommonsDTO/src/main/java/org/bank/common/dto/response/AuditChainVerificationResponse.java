package org.bank.common.dto.response;

/**
 * Result of recomputing the audit hash chain. When {@code valid} is false, {@code firstBrokenId} is the first record
 * whose content or link does not match and {@code reason} says why.
 */
public record AuditChainVerificationResponse(
        boolean valid,
        long checkedRecords,
        Long firstBrokenId,
        String reason
) {
}
