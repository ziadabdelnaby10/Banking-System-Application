package org.bank.common.exception;

import org.bank.common.error.ErrorCode;

/** A downstream service could not be reached or failed; the message is safe to show to callers. */
public class GatewayUnavailableException extends BankException {

    public GatewayUnavailableException(String service) {
        super(ErrorCode.SERVICE_UNAVAILABLE, service + " is temporarily unavailable");
    }
}
