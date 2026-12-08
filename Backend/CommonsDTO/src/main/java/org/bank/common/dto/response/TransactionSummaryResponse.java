package org.bank.common.dto.response;

import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.dto.enums.TransactionType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Compact row for transaction lists. */
public record TransactionSummaryResponse(
        UUID id,
        String txnRef,
        TransactionType type,
        TransactionStatus status,
        BigDecimal amount,
        String currency,
        UUID fromAccountId,
        UUID toAccountId,
        OffsetDateTime createdAt
) {
}
