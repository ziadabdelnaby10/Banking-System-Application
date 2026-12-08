package org.bank.transaction.model;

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
import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.dto.enums.TransactionType;
import org.bank.common.exception.BusinessRuleException;
import org.bank.common.util.UuidV7Generator;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A money movement request. The aggregate owns its lifecycle: every status change goes through a method here, which
 * enforces {@link TransactionStateMachine} and the maker-checker rule, so no other class can put it in an invalid state.
 * Account ids are plain values (the Account service owns accounts); a null side is the bank's cash account.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "transactions")
public class Transaction {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "txn_ref", nullable = false, updatable = false, length = 40)
    private String txnRef;

    @Enumerated(EnumType.STRING)
    @Column(name = "txn_type", nullable = false, updatable = false, length = 20)
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private TransactionStatus status;

    @Column(name = "amount", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3, columnDefinition = "char(3)")
    private String currency;

    @Column(name = "from_account_id", updatable = false)
    private UUID fromAccountId;

    @Column(name = "to_account_id", updatable = false)
    private UUID toAccountId;

    @Column(name = "branch_code", nullable = false, updatable = false, length = 20)
    private String branchCode;

    @Column(name = "description", updatable = false, length = 140)
    private String description;

    @Column(name = "reversal_of", updatable = false)
    private UUID reversalOf;

    @Column(name = "ledger_batch_id")
    private UUID ledgerBatchId;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "correlation_id", nullable = false, updatable = false, length = 64)
    private String correlationId;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "approval_task_id")
    private UUID approvalTaskId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "posted_at")
    private OffsetDateTime postedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** Creates a DRAFT; call {@link #submit(boolean, OffsetDateTime)} to move it forward. */
    public static Transaction draft(String txnRef, TransactionType type, BigDecimal amount, String currency,
                                    UUID fromAccountId, UUID toAccountId, String branchCode, String description,
                                    UUID reversalOf, String correlationId, UUID createdBy, OffsetDateTime now) {
        Transaction t = new Transaction();
        t.txnRef = txnRef;
        t.type = type;
        t.status = TransactionStatus.DRAFT;
        t.amount = amount;
        t.currency = currency;
        t.fromAccountId = fromAccountId;
        t.toAccountId = toAccountId;
        t.branchCode = branchCode;
        t.description = description;
        t.reversalOf = reversalOf;
        t.correlationId = correlationId;
        t.createdBy = createdBy;
        t.createdAt = now;
        t.updatedAt = now;
        return t;
    }

    /** DRAFT to PENDING_APPROVAL (a checker must decide) or straight to APPROVED. */
    public void submit(boolean requiresApproval, OffsetDateTime now) {
        moveTo(requiresApproval ? TransactionStatus.PENDING_APPROVAL : TransactionStatus.APPROVED, now);
    }

    /** Maker-checker: the checker must be a different user than the maker. */
    public void approve(UUID checker, OffsetDateTime now) {
        requireDifferentFromMaker(checker);
        moveTo(TransactionStatus.APPROVED, now);
        this.approvedBy = checker;
    }

    public void reject(UUID checker, OffsetDateTime now) {
        requireDifferentFromMaker(checker);
        moveTo(TransactionStatus.REJECTED, now);
        this.approvedBy = checker;
    }

    /**
     * Closes a pending transaction without the maker-checker test: used when the Approval service rejected or
     * cancelled the task (the maker may have cancelled it), or when the task could not be created at all.
     */
    public void closeAsRejected(UUID actor, OffsetDateTime now) {
        moveTo(TransactionStatus.REJECTED, now);
        this.approvedBy = actor;
    }

    /** Remembers the Approval task that decides this transaction. */
    public void attachApprovalTask(UUID taskId, OffsetDateTime now) {
        this.approvalTaskId = taskId;
        this.updatedAt = now;
    }

    public void markPosted(UUID batchId, OffsetDateTime now) {
        moveTo(TransactionStatus.POSTED, now);
        this.ledgerBatchId = batchId;
        this.postedAt = now;
        this.failureReason = null;
    }

    public void markFailed(String reason, OffsetDateTime now) {
        moveTo(TransactionStatus.FAILED, now);
        this.failureReason = reason == null ? null : reason.substring(0, Math.min(reason.length(), 500));
    }

    /** FAILED back to APPROVED so the posting can be attempted again. */
    public void retry(OffsetDateTime now) {
        moveTo(TransactionStatus.APPROVED, now);
    }

    public boolean needsDecision() {
        return status == TransactionStatus.PENDING_APPROVAL;
    }

    private void requireDifferentFromMaker(UUID checker) {
        if (createdBy.equals(checker)) {
            throw new BusinessRuleException("A transaction cannot be decided by the user who created it");
        }
    }

    private void moveTo(TransactionStatus target, OffsetDateTime now) {
        TransactionStateMachine.require(status, target);
        this.status = target;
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
