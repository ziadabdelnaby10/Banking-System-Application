package org.bank.common.dto.enums;

/** Lifecycle of an approval task. Only PENDING can change; every other status is final (ADR-005). EXPIRED: nobody decided in time. */
public enum ApprovalStatus {
    PENDING,
    APPROVED,
    REJECTED,
    CANCELLED,
    EXPIRED
}
