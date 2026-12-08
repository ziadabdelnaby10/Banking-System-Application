package org.bank.common.dto.enums;

/** Kind of money movement handled by the Transaction service. */
public enum TransactionType {
    /** Move funds between two customer accounts. */
    TRANSFER,
    /** Cash in: debits the bank cash account, credits the customer account. */
    DEPOSIT,
    /** Cash out: debits the customer account, credits the bank cash account. */
    WITHDRAWAL,
    /** Posts the opposite entries of an earlier POSTED transaction. */
    REVERSAL
}
