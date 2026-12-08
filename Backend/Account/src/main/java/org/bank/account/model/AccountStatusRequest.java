package org.bank.account.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.util.UuidV7Generator;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A freeze, unfreeze or close that waits for a checker's decision. It leaves PENDING exactly once; later events for the
 * same approval task are ignored, which makes the Kafka consumer idempotent.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "account_status_requests")
public class AccountStatusRequest {

    private static final int NOTE_MAX = 500;

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, updatable = false, length = 20)
    private ApprovalAction action;

    @Column(name = "reason", nullable = false, updatable = false, length = 500)
    private String reason;

    @Column(name = "requested_by", nullable = false, updatable = false)
    private UUID requestedBy;

    @Column(name = "approval_task_id", nullable = false, updatable = false)
    private UUID approvalTaskId;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 20)
    private AccountStatusRequestState state;

    @Column(name = "outcome_note", length = 500)
    private String outcomeNote;

    @Column(name = "correlation_id", updatable = false, length = 64)
    private String correlationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    public static AccountStatusRequest open(UUID accountId, ApprovalAction action, String reason, UUID requestedBy,
                                            UUID approvalTaskId, String correlationId, OffsetDateTime now) {
        AccountStatusRequest request = new AccountStatusRequest();
        request.accountId = accountId;
        request.action = action;
        request.reason = reason.trim();
        request.requestedBy = requestedBy;
        request.approvalTaskId = approvalTaskId;
        request.state = AccountStatusRequestState.PENDING;
        request.correlationId = correlationId;
        request.createdAt = now;
        return request;
    }

    public boolean isPending() {
        return state == AccountStatusRequestState.PENDING;
    }

    public void markApplied(String note, OffsetDateTime now) {
        finish(AccountStatusRequestState.APPLIED, note, now);
    }

    public void markRejected(String note, OffsetDateTime now) {
        finish(AccountStatusRequestState.REJECTED, note, now);
    }

    public void markCancelled(String note, OffsetDateTime now) {
        finish(AccountStatusRequestState.CANCELLED, note, now);
    }

    public void markFailed(String note, OffsetDateTime now) {
        finish(AccountStatusRequestState.FAILED, note, now);
    }

    private void finish(AccountStatusRequestState next, String note, OffsetDateTime now) {
        if (!isPending()) {
            throw new IllegalStateException("Request " + id + " is already " + state);
        }
        this.state = next;
        this.outcomeNote = note == null ? null : note.length() <= NOTE_MAX ? note : note.substring(0, NOTE_MAX);
        this.decidedAt = now;
    }

    // Assigned on persist so Spring Data treats the entity as new and inserts without a prior SELECT.
    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = UuidV7Generator.generateUUIDV7();
        }
    }
}
