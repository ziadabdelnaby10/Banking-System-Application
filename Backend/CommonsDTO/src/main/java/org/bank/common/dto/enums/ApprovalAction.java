package org.bank.common.dto.enums;

/** The high-risk operation awaiting a checker's decision. */
public enum ApprovalAction {
    FREEZE,
    UNFREEZE,
    CLOSE,
    KYC_REVIEW,
    POST_TRANSACTION,
    REVERSE_TRANSACTION,
    ROLE_CHANGE
}
