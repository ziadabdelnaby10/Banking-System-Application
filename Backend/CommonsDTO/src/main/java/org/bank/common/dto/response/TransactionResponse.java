package org.bank.common.dto.response;

import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.dto.enums.TransactionType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Full view of a transaction. {@code fromAccountId} / {@code toAccountId} are null on the side that is the bank cash account. */
public record TransactionResponse(
        UUID id,
        String txnRef,
        TransactionType type,
        TransactionStatus status,
        BigDecimal amount,
        String currency,
        UUID fromAccountId,
        UUID toAccountId,
        String branchCode,
        String description,
        UUID reversalOf,
        UUID ledgerBatchId,
        String failureReason,
        String correlationId,
        UUID createdBy,
        UUID approvedBy,
        UUID approvalTaskId,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        OffsetDateTime postedAt
) {
}
