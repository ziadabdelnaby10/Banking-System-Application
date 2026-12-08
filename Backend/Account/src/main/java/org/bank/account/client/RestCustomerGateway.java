package org.bank.account.client;

import org.bank.account.service.CustomerGateway;
import org.bank.common.dto.response.CustomerEligibilityResponse;
import org.bank.common.exception.GatewayUnavailableException;
import org.bank.common.exception.ResourceNotFoundException;
import org.bank.common.security.client.ClientResilience;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/** Reads {@code GET /internal/v1/customers/{id}/eligibility}; reads are safe to retry. */
public class RestCustomerGateway implements CustomerGateway {

    private static final Logger log = LoggerFactory.getLogger(RestCustomerGateway.class);

    private final RestClient client;
    private final ClientResilience resilience;

    public RestCustomerGateway(RestClient client, ClientResilience resilience) {
        this.client = client;
        this.resilience = resilience;
    }

    @Override
    public CustomerEligibilityResponse find(UUID customerId) {
        return resilience.call(() -> lookup(customerId));
    }

    private CustomerEligibilityResponse lookup(UUID customerId) {
        try {
            CustomerEligibilityResponse customer = client.get()
                    .uri("/internal/v1/customers/{id}/eligibility", customerId).retrieve()
                    .body(CustomerEligibilityResponse.class);
            if (customer == null) {
                throw new GatewayUnavailableException("Customer service");
            }
            return customer;
        } catch (HttpClientErrorException.NotFound e) {
            throw new ResourceNotFoundException("Customer", customerId);
        } catch (RestClientException e) {
            log.error("Customer lookup failed for {}", customerId, e);
            throw new GatewayUnavailableException("Customer service");
        }
    }
}
