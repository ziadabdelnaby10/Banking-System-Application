package org.bank.approval.client;

import org.bank.approval.service.RecordFactsGateway;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.response.RecordFactsResponse;
import org.bank.common.exception.GatewayUnavailableException;
import org.bank.common.exception.ResourceNotFoundException;
import org.bank.common.security.client.ClientResilience;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;
import java.util.UUID;

/** Reads {@code GET /internal/v1/{accounts|transactions}/{id}/facts}; reads are safe to retry. */
public class RestRecordFactsGateway implements RecordFactsGateway {

    private static final Logger log = LoggerFactory.getLogger(RestRecordFactsGateway.class);

    private final Map<ApprovalEntityType, RestClient> clients;
    private final Map<ApprovalEntityType, String> paths = Map.of(
            ApprovalEntityType.ACCOUNT, "/internal/v1/accounts/{id}/facts",
            ApprovalEntityType.TRANSACTION, "/internal/v1/transactions/{id}/facts");
    private final ClientResilience resilience;

    public RestRecordFactsGateway(Map<ApprovalEntityType, RestClient> clients, ClientResilience resilience) {
        this.clients = clients;
        this.resilience = resilience;
    }

    @Override
    public boolean supports(ApprovalEntityType type) {
        return clients.containsKey(type);
    }

    @Override
    public RecordFactsResponse find(ApprovalEntityType type, UUID id) {
        return resilience.call(() -> lookup(type, id));
    }

    private RecordFactsResponse lookup(ApprovalEntityType type, UUID id) {
        try {
            RecordFactsResponse facts = clients.get(type).get().uri(paths.get(type), id).retrieve()
                    .body(RecordFactsResponse.class);
            if (facts == null) {
                throw new GatewayUnavailableException(type + " owner service");
            }
            return facts;
        } catch (HttpClientErrorException.NotFound e) {
            throw new ResourceNotFoundException(type.name(), id);
        } catch (RestClientException e) {
            log.error("Facts lookup failed for {} {}", type, id, e);
            throw new GatewayUnavailableException(type + " owner service");
        }
    }
}
