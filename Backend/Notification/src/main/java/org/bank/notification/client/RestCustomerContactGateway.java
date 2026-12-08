package org.bank.notification.client;

import org.bank.common.dto.response.CustomerContactResponse;
import org.bank.common.exception.GatewayUnavailableException;
import org.bank.common.security.client.ClientResilience;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Optional;
import java.util.UUID;

/** Reads {@code GET /internal/v1/customers/{id}/contact}; reads are safe to retry. */
public class RestCustomerContactGateway implements CustomerContactGateway {

    private static final Logger log = LoggerFactory.getLogger(RestCustomerContactGateway.class);

    private final RestClient client;
    private final ClientResilience resilience;

    public RestCustomerContactGateway(RestClient client, ClientResilience resilience) {
        this.client = client;
        this.resilience = resilience;
    }

    @Override
    public Optional<CustomerContactResponse> find(UUID customerId) {
        return resilience.call(() -> lookup(customerId));
    }

    private Optional<CustomerContactResponse> lookup(UUID customerId) {
        try {
            CustomerContactResponse contact = client.get().uri("/internal/v1/customers/{id}/contact", customerId)
                    .retrieve().body(CustomerContactResponse.class);
            if (contact == null) {
                throw new GatewayUnavailableException("Customer service");
            }
            return Optional.of(contact);
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (RestClientException e) {
            log.error("Customer contact lookup failed for {}", customerId, e);
            throw new GatewayUnavailableException("Customer service");
        }
    }
}
