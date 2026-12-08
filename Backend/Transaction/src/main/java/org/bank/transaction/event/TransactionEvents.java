package org.bank.transaction.event;

import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.dto.enums.TransactionType;

import java.math.BigDecimal;
import java.util.UUID;

/** Event names and payloads written to the outbox (ADR-006). Names follow {@code <aggregate>.<fact>}. */
public final class TransactionEvents {

    public static final String AGGREGATE = "TRANSACTION";

    public static final String CREATED = "transaction.created";
    public static final String PENDING_APPROVAL = "transaction.pending-approval";
    public static final String APPROVED = "transaction.approved";
    public static final String REJECTED = "transaction.rejected";
    public static final String POSTED = "transaction.posted";
    public static final String FAILED = "transaction.failed";

    private TransactionEvents() {
    }

    /** One payload shape for every transaction event; {@code reason} is set for decisions and failures. */
    public record TransactionEvent(UUID transactionId, String txnRef, TransactionType type, TransactionStatus status,
                                   BigDecimal amount, String currency, UUID fromAccountId, UUID toAccountId,
                                   UUID actor, String reason) {
    }

    public static String eventFor(TransactionStatus status) {
        return switch (status) {
            case DRAFT -> CREATED;
            case PENDING_APPROVAL -> PENDING_APPROVAL;
            case APPROVED -> APPROVED;
            case REJECTED -> REJECTED;
            case POSTED -> POSTED;
            case FAILED -> FAILED;
        };
    }
}
