package org.bank.transaction.repository;

import jakarta.validation.constraints.Size;
import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.dto.enums.TransactionType;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Optional filters of the transaction list. {@code accountId} matches either side of the movement; {@code from} is
 * inclusive and {@code to} exclusive.
 */
public record TransactionSearchCriteria(
        TransactionStatus status,
        TransactionType type,
        UUID accountId,
        @Size(max = 40) String txnRef,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to) {
}
