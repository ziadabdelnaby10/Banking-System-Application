package org.bank.account.service;

import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.request.CreateApprovalTaskRequest;

import java.util.Optional;
import java.util.UUID;

/** Port to the Approval service (ADR-005). Calls carry the caller's token, so the maker is the real user. */
public interface ApprovalGateway {

    /** @return the id of the new approval task */
    UUID submit(CreateApprovalTaskRequest request);

    /**
     * The PENDING task for this record and action that {@code makerId} submitted, if any. Used to adopt a task whose
     * creation succeeded but whose response was lost, so the retry does not stay blocked by an orphan.
     */
    Optional<UUID> findPendingTask(ApprovalEntityType entityType, UUID entityId, ApprovalAction action, UUID makerId);

    /** Best-effort withdrawal of a task whose request could not be stored. */
    void cancel(UUID taskId, String reason);
}
