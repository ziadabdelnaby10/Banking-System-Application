package org.bank.notification.client;

import org.bank.common.dto.response.CustomerContactResponse;

import java.util.Optional;
import java.util.UUID;

/** Looks up where to reach a customer. Events carry ids only, so customer-facing mail needs this first. */
public interface CustomerContactGateway {

    /** @return the contact, or empty when the customer is unknown; throws when Customer is unreachable (event is retried) */
    Optional<CustomerContactResponse> find(UUID customerId);
}
