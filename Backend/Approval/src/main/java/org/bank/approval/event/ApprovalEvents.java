package org.bank.approval.event;

import org.bank.approval.model.ApprovalTask;
import org.bank.common.dto.dto.ApprovalDecision;

import java.util.UUID;

/** Event names written to the outbox (ADR-006). Names follow {@code <aggregate>.<fact>}; the payload is {@link ApprovalDecision}. */
public final class ApprovalEvents {

    public static final String AGGREGATE = "APPROVAL";

    public static final String CREATED = "approval.created";
    public static final String APPROVED = "approval.approved";
    public static final String REJECTED = "approval.rejected";
    public static final String CANCELLED = "approval.cancelled";
    public static final String EXPIRED = "approval.expired";

    private ApprovalEvents() {
    }

    public static ApprovalDecision payloadOf(ApprovalTask task, UUID actor) {
        return new ApprovalDecision(task.getId(), task.getEntityType(), task.getEntityId(), task.getAction(),
                task.getStatus(), task.getMakerId(), actor, task.getReason());
    }
}
