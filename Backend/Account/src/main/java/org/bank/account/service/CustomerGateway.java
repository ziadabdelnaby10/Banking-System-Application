package org.bank.account.service;

import org.bank.common.dto.response.CustomerEligibilityResponse;

import java.util.UUID;

/** Port to the Customer service. Calls carry a service token: opening an account is not the customer's own action. */
public interface CustomerGateway {

    /** @throws org.bank.common.exception.ResourceNotFoundException when the customer is unknown */
    CustomerEligibilityResponse find(UUID customerId);
}
