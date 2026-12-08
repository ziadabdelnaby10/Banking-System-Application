package org.bank.common.dto.response;

import org.bank.common.dto.enums.TransactionStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

/** One audited status transition of a transaction. */
public record TransactionStatusHistoryResponse(
        UUID id,
        TransactionStatus fromStatus,
        TransactionStatus toStatus,
        String reason,
        UUID changedBy,
        OffsetDateTime changedAt
) {
}
