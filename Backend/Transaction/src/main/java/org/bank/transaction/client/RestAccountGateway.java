package org.bank.transaction.client;

import org.bank.common.dto.response.AccountResponse;
import org.bank.common.exception.ResourceNotFoundException;
import org.bank.transaction.service.AccountGateway;
import org.bank.common.dto.dto.AccountInfo;
import org.bank.common.exception.GatewayUnavailableException;
import org.bank.common.security.client.ClientResilience;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/** Reads accounts from {@code GET /api/v1/accounts/{id}} with the caller's token. */
public class RestAccountGateway implements AccountGateway {

    private static final Logger log = LoggerFactory.getLogger(RestAccountGateway.class);

    private final RestClient client;
    private final ClientResilience resilience;

    public RestAccountGateway(RestClient client) {
        this(client, null);
    }

    /** @param resilience retry (reads are safe to repeat) and circuit breaker; null for none */
    public RestAccountGateway(RestClient client, ClientResilience resilience) {
        this.client = client;
        this.resilience = resilience;
    }

    @Override
    public AccountInfo find(UUID accountId) {
        return resilience == null ? lookup(accountId) : resilience.call(() -> lookup(accountId));
    }

    private AccountInfo lookup(UUID accountId) {
        try {
            AccountResponse account = client.get().uri("/api/v1/accounts/{id}", accountId).retrieve().body(AccountResponse.class);
            if (account == null) {
                throw new GatewayUnavailableException("Account service");
            }
            return new AccountInfo(account.id(), account.branchCode(), account.currency(), account.status());
        } catch (HttpClientErrorException e) {
            // 404 (unknown, or outside the caller's branch) and 403 look the same to the caller: no existence leak.
            log.warn("Account {} not usable: {}", accountId, e.getStatusCode());
            throw new ResourceNotFoundException("Account", accountId);
        } catch (RestClientException e) {
            log.error("Account lookup failed for {}", accountId, e);
            throw new GatewayUnavailableException("Account service");
        }
    }
}
