package org.bank.common.dto.enums;

/**
 * Lifecycle of a transaction: DRAFT -> (PENDING_APPROVAL ->) APPROVED -> POSTED, with REJECTED and FAILED as
 * the non-successful terminal states (FAILED may be retried).
 */
public enum TransactionStatus {
    DRAFT,
    PENDING_APPROVAL,
    APPROVED,
    POSTED,
    REJECTED,
    FAILED
}
