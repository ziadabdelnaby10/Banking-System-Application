package org.bank.approval.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.enums.ApprovalStatus;
import org.bank.common.exception.BusinessRuleException;
import org.bank.common.util.UuidV7Generator;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A maker-checker task. The aggregate owns its lifecycle: a task is decided exactly once (PENDING to APPROVED,
 * REJECTED or CANCELLED) and the checker must differ from the maker, so no other class can break the rule.
 * {@code entityId} refers to a record owned by another service and is therefore a plain value.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "approvals")
public class ApprovalTask {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "policy_code", nullable = false, updatable = false, length = 80)
    private String policyCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "entity_type", nullable = false, updatable = false, length = 30)
    private ApprovalEntityType entityType;

    @Column(name = "entity_id", nullable = false, updatable = false)
    private UUID entityId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, updatable = false, length = 30)
    private ApprovalAction action;

    @Column(name = "branch_code", nullable = false, updatable = false, length = 20)
    private String branchCode;

    @Column(name = "amount", updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", updatable = false, length = 3, columnDefinition = "char(3)")
    private String currency;

    @Column(name = "summary", updatable = false, length = 500)
    private String summary;

    @Column(name = "maker_id", nullable = false, updatable = false)
    private UUID makerId;

    @Column(name = "checker_id")
    private UUID checkerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ApprovalStatus status;

    @Column(name = "reason", length = 500)
    private String reason;

    @Column(name = "correlation_id", nullable = false, updatable = false, length = 64)
    private String correlationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public static ApprovalTask open(String policyCode, ApprovalEntityType entityType, UUID entityId, ApprovalAction action,
                                    String branchCode, BigDecimal amount, String currency, String summary,
                                    UUID makerId, String correlationId, OffsetDateTime now) {
        ApprovalTask task = new ApprovalTask();
        task.policyCode = policyCode;
        task.entityType = entityType;
        task.entityId = entityId;
        task.action = action;
        task.branchCode = branchCode;
        task.amount = amount;
        task.currency = currency;
        task.summary = summary;
        task.makerId = makerId;
        task.correlationId = correlationId;
        task.status = ApprovalStatus.PENDING;
        task.createdAt = now;
        task.updatedAt = now;
        return task;
    }

    /** Maker-checker: the checker must be a different user than the maker. */
    public void approve(UUID checker, String reason, OffsetDateTime now) {
        decideAsChecker(checker, ApprovalStatus.APPROVED, reason, now);
    }

    public void reject(UUID checker, String reason, OffsetDateTime now) {
        decideAsChecker(checker, ApprovalStatus.REJECTED, reason, now);
    }

    /** The maker withdraws the request; only the maker may do so. */
    public void cancel(UUID actor, String reason, OffsetDateTime now) {
        if (!makerId.equals(actor)) {
            throw new BusinessRuleException("Only the user who submitted the task can cancel it");
        }
        requirePending();
        finish(ApprovalStatus.CANCELLED, reason, now);
    }

    /** Closes a task nobody decided in time. No checker is recorded. */
    public void expire(String reason, OffsetDateTime now) {
        requirePending();
        finish(ApprovalStatus.EXPIRED, reason, now);
    }

    private void decideAsChecker(UUID checker, ApprovalStatus outcome, String reason, OffsetDateTime now) {
        if (makerId.equals(checker)) {
            throw new BusinessRuleException("An approval task cannot be decided by the user who submitted it");
        }
        requirePending();
        this.checkerId = checker;
        finish(outcome, reason, now);
    }

    private void requirePending() {
        if (status != ApprovalStatus.PENDING) {
            throw new BusinessRuleException("The approval task is already " + status + " and cannot change");
        }
    }

    private void finish(ApprovalStatus outcome, String reason, OffsetDateTime now) {
        this.status = outcome;
        this.reason = reason;
        this.decidedAt = now;
        this.updatedAt = now;
    }

    // Assigned on persist (not in the factory) so Spring Data sees a new entity and inserts without a prior SELECT.
    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = UuidV7Generator.generateUUIDV7();
        }
    }
}
