package org.bank.transaction.client;

import org.bank.common.dto.request.CreateApprovalTaskRequest;
import org.bank.common.dto.request.DecideApprovalRequest;
import org.bank.common.dto.response.ApprovalTaskResponse;
import org.bank.common.error.ApiErrorDetail;
import org.bank.common.exception.BusinessRuleException;
import org.bank.common.exception.DuplicateResourceException;
import org.bank.common.exception.GatewayUnavailableException;
import org.bank.transaction.service.ApprovalGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/**
 * Submits tasks to {@code POST /api/v1/approvals/tasks}. Submitting is not retried: a repeat after a lost response
 * would be refused as a duplicate of the task that did get created.
 */
public class RestApprovalGateway implements ApprovalGateway {

    private static final Logger log = LoggerFactory.getLogger(RestApprovalGateway.class);
    private static final String TASKS = "/api/v1/approvals/tasks";

    private final RestClient client;

    public RestApprovalGateway(RestClient client) {
        this.client = client;
    }

    @Override
    public UUID submit(CreateApprovalTaskRequest request) {
        try {
            ApprovalTaskResponse task = client.post().uri(TASKS).body(request).retrieve().body(ApprovalTaskResponse.class);
            if (task == null || task.id() == null) {
                throw new GatewayUnavailableException("Approval service");
            }
            return task.id();
        } catch (HttpClientErrorException e) {
            log.warn("Approval refused the task for {} {}: {}", request.entityType(), request.entityId(), e.getStatusCode());
            throw refusal(e);
        } catch (RestClientException e) {
            log.error("Approval call failed for {} {}", request.entityType(), request.entityId(), e);
            throw new GatewayUnavailableException("Approval service");
        }
    }

    @Override
    public void cancel(UUID taskId, String reason) {
        try {
            client.post().uri(TASKS + "/{id}/cancel", taskId).body(new DecideApprovalRequest(reason)).retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            log.error("Could not cancel approval task {}; cancel it from the Approval inbox", taskId, e);
        }
    }

    private static RuntimeException refusal(HttpClientErrorException e) {
        int status = e.getStatusCode().value();
        if (status == 401 || status == 403) {
            return new BusinessRuleException("You are not permitted to submit approval requests");
        }
        String message = "The Approval service refused the request";
        try {
            ApiErrorDetail detail = e.getResponseBodyAs(ApiErrorDetail.class);
            if (detail != null && detail.message() != null) {
                message = detail.message();
            }
        } catch (RuntimeException ignored) {
            // keep the generic message
        }
        return status == 409 ? new DuplicateResourceException(message) : new BusinessRuleException(message);
    }
}
