package org.bank.common.exception;

import org.bank.common.error.ErrorCode;

/** The Ledger refused a posting for a business reason (unbalanced, insufficient funds, ...). */
public class LedgerRejectedException extends BankException {

    public LedgerRejectedException(String message) {
        super(ErrorCode.BUSINESS_RULE_VIOLATION, message);
    }
}
