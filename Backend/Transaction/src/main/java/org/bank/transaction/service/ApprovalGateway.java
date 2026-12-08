package org.bank.transaction.service;

import org.bank.common.dto.request.CreateApprovalTaskRequest;

import java.util.UUID;

/** Port to the Approval service (ADR-005). Calls carry the caller's token, so the maker is the real user. */
public interface ApprovalGateway {

    /** @return the id of the new approval task */
    UUID submit(CreateApprovalTaskRequest request);

    /** Best-effort withdrawal of a task whose transaction could not be updated. */
    void cancel(UUID taskId, String reason);
}
