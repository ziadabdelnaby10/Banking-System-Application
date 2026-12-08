package org.bank.transaction.service;

import org.bank.common.dto.dto.AccountInfo;
import org.bank.common.exception.GatewayUnavailableException;

import java.util.UUID;

/** Outbound port to the Account service. */
public interface AccountGateway {

    /**
     * Looks the account up with the caller's credentials, so accounts outside the caller's branch are "not found".
     *
     * @throws org.bank.common.exception.ResourceNotFoundException unknown account or not visible to the caller
     * @throws GatewayUnavailableException                          the Account service could not be reached
     */
    AccountInfo find(UUID accountId);
}
