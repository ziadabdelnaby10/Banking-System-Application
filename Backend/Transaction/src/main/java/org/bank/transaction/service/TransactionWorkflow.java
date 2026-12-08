package org.bank.transaction.service;

import lombok.RequiredArgsConstructor;
import org.bank.common.dto.dto.NewTransaction;
import org.bank.common.dto.dto.ApprovalDecision;
import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.exception.BusinessRuleException;
import org.bank.common.security.correlation.CorrelationIds;
import org.bank.common.security.principal.CurrentUser;
import org.bank.common.util.UuidV7Generator;
import org.bank.transaction.model.Transaction;
import org.bank.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * The database-only steps of the lifecycle. Each method is one short transaction that changes the transaction, writes
 * its audit row and its outbox event together. Calls to other services happen outside these transactions
 * ({@link TransactionPoster}), so a slow Ledger never holds a database connection or row lock.
 */
@Component
@RequiredArgsConstructor
public class TransactionWorkflow {

    private final TransactionRepository transactions;
    private final TransactionAccess access;
    private final TransactionReferenceGenerator references;
    private final TransactionLimitPolicy limits;
    private final ApprovalPolicy approvals;
    private final IdempotencyService idempotency;
    private final TransitionRecorder recorder;
    private final Clock clock;

    /** Creates the transaction and moves it to PENDING_APPROVAL, or straight to APPROVED when no checker is needed. */
    @Transactional
    public Transaction submit(NewTransaction request, String idempotencyKey, String requestHash) {
        UUID actor = CurrentUser.require().userId();
        OffsetDateTime now = OffsetDateTime.now(clock);
        String correlationId = correlationId();

        limits.check(request.type(), request.fromAccountId(), request.amount());

        Transaction transaction = transactions.save(Transaction.draft(references.next(), request.type(), request.amount(),
                request.currency(), request.fromAccountId(), request.toAccountId(), request.branchCode(),
                request.description(), request.reversalOf(), correlationId, actor, now));
        recorder.record(transaction, null, request.reason(), actor);

        transaction.submit(approvals.requiresApproval(request.type(), request.amount()), now);
        recorder.record(transaction, TransactionStatus.DRAFT, null, actor);

        idempotency.remember(actor, idempotencyKey, requestHash, transaction.getId(), correlationId);
        return transaction;
    }

    @Transactional
    public Transaction approve(UUID id, String reason) {
        UUID actor = CurrentUser.require().userId();
        Transaction transaction = access.require(id);
        TransactionStatus from = transaction.getStatus();
        transaction.approve(actor, OffsetDateTime.now(clock));
        recorder.record(transaction, from, reason, actor);
        return transaction;
    }

    @Transactional
    public Transaction reject(UUID id, String reason) {
        UUID actor = CurrentUser.require().userId();
        Transaction transaction = access.require(id);
        TransactionStatus from = transaction.getStatus();
        transaction.reject(actor, OffsetDateTime.now(clock));
        recorder.record(transaction, from, reason, actor);
        return transaction;
    }

    /** Records the Approval task that will decide a PENDING_APPROVAL transaction. */
    @Transactional
    public Transaction attachApprovalTask(UUID id, UUID taskId) {
        Transaction transaction = access.require(id);
        transaction.attachApprovalTask(taskId, OffsetDateTime.now(clock));
        return transaction;
    }

    /** Closes a PENDING_APPROVAL transaction whose approval task could not be created, so nothing is left waiting. */
    @Transactional
    public Transaction withdrawPending(UUID id, String reason) {
        UUID actor = CurrentUser.require().userId();
        Transaction transaction = access.require(id);
        TransactionStatus from = transaction.getStatus();
        transaction.closeAsRejected(actor, OffsetDateTime.now(clock));
        recorder.record(transaction, from, reason, actor);
        return transaction;
    }

    /**
     * Applies an {@code approval.*} event. Idempotent: only a PENDING_APPROVAL transaction changes, so a redelivery
     * finds the decision already applied. The row is locked for the duration.
     *
     * @return the transaction, or null when no transaction waits for this task (another service's task)
     */
    @Transactional
    public Transaction applyDecision(String eventType, ApprovalDecision decision) {
        Transaction transaction = transactions.findByApprovalTaskIdForUpdate(decision.approvalId()).orElse(null);
        if (transaction == null || !transaction.needsDecision()) {
            return transaction;
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        TransactionStatus from = transaction.getStatus();
        switch (eventType) {
            case "approval.approved" -> transaction.approve(decision.actorId(), now);
            case "approval.rejected", "approval.cancelled", "approval.expired" -> transaction.closeAsRejected(decision.actorId(), now);
            default -> {
                return transaction;
            }
        }
        recorder.record(transaction, from, decision.reason(), decision.actorId());
        return transaction;
    }

    /**
     * Makes a FAILED transaction postable again. An APPROVED one (posting never completed, e.g. the service stopped
     * midway) is returned unchanged: posting it again is safe because the Ledger deduplicates on the reference.
     */
    @Transactional
    public Transaction prepareRetry(UUID id) {
        UUID actor = CurrentUser.require().userId();
        Transaction transaction = access.require(id);
        if (transaction.getStatus() == TransactionStatus.APPROVED) {
            return transaction;
        }
        if (transaction.getStatus() != TransactionStatus.FAILED) {
            throw new BusinessRuleException("Only FAILED or APPROVED transactions can be retried");
        }
        transaction.retry(OffsetDateTime.now(clock));
        recorder.record(transaction, TransactionStatus.FAILED, "Retry requested", actor);
        return transaction;
    }

    private static String correlationId() {
        String current = CorrelationIds.current();
        return current != null ? current : UuidV7Generator.generateUUIDV7().toString();
    }
}
