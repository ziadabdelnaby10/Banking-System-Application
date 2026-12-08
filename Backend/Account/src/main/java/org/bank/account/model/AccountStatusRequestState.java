package org.bank.account.model;

/** How a requested status change ended; PENDING until the Approval service decides. */
public enum AccountStatusRequestState {
    PENDING,
    APPLIED,
    REJECTED,
    CANCELLED,
    /** Approved, but the account no longer allowed the change (for example it was closed meanwhile). */
    FAILED
}
