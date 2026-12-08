package org.bank.transaction.service;

import lombok.extern.slf4j.Slf4j;
import org.bank.common.dto.dto.ApprovalDecision;
import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.dto.enums.TransactionType;
import org.bank.common.dto.request.CreateApprovalTaskRequest;
import org.bank.transaction.model.Transaction;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Maker-checker through the Approval service (ADR-005).
 *
 * <p>Off ({@code bank.transaction.approval.enabled=false}, the default): a PENDING_APPROVAL transaction is decided by the
 * local approve/reject endpoints. On: the transaction waits for the task in Approval, and the {@code approval.*} event
 * decides it ({@link #onDecision}); the local endpoints are refused. Not transactional itself: remote calls never run
 * inside a database transaction.
 */
@Slf4j
@Component
public class TransactionApprovalFlow {

    static final String EVENT_APPROVED = "approval.approved";

    private final TransactionWorkflow workflow;
    private final TransactionPoster poster;
    private final ObjectProvider<ApprovalGateway> gatewayProvider;
    private final boolean enabled;

    public TransactionApprovalFlow(TransactionWorkflow workflow, TransactionPoster poster,
                                   ObjectProvider<ApprovalGateway> gatewayProvider,
                                   @Value("${bank.transaction.approval.enabled:false}") boolean enabled) {
        this.workflow = workflow;
        this.poster = poster;
        this.gatewayProvider = gatewayProvider;
        this.enabled = enabled;
    }

    public boolean enabled() {
        return enabled;
    }

    /**
     * Submits a PENDING_APPROVAL transaction to Approval and links the task. When the task cannot be created the
     * transaction is closed (REJECTED) so nothing waits for a decision that can never arrive, and the error is rethrown.
     */
    public Transaction request(Transaction transaction) {
        ApprovalGateway gateway = gatewayProvider.getIfAvailable();
        if (gateway == null) {
            throw new IllegalStateException("bank.transaction.approval.enabled is true but no ApprovalGateway is configured");
        }
        boolean reversal = transaction.getType() == TransactionType.REVERSAL;
        UUID taskId;
        try {
            // The reversal policy has no threshold, so it takes no amount; the high-value policy needs both.
            taskId = gateway.submit(new CreateApprovalTaskRequest(
                    reversal ? "TRANSACTION_REVERSAL" : "HIGH_VALUE_TRANSFER", ApprovalEntityType.TRANSACTION,
                    transaction.getId(), reversal ? ApprovalAction.REVERSE_TRANSACTION : ApprovalAction.POST_TRANSACTION,
                    transaction.getBranchCode(), reversal ? null : transaction.getAmount(),
                    reversal ? null : transaction.getCurrency(), summaryOf(transaction)));
        } catch (RuntimeException e) {
            workflow.withdrawPending(transaction.getId(), "Approval request could not be submitted: " + e.getMessage());
            throw e;
        }
        try {
            return workflow.attachApprovalTask(transaction.getId(), taskId);
        } catch (RuntimeException e) {
            gateway.cancel(taskId, "Transaction could not be updated by the transaction service");
            workflow.withdrawPending(transaction.getId(), "Approval task could not be linked");
            throw e;
        }
    }

    /**
     * Handles an {@code approval.*} event: applies the decision and, on approval, posts to the Ledger. Safe to repeat: a
     * redelivery finds the decision applied, and an APPROVED transaction (posting interrupted) is posted again, which the
     * Ledger deduplicates on the transaction reference.
     */
    public void onDecision(String eventType, ApprovalDecision decision) {
        if (decision.entityType() != ApprovalEntityType.TRANSACTION) {
            return;
        }
        Transaction transaction = workflow.applyDecision(eventType, decision);
        if (transaction == null) {
            log.warn("Ignoring {} for approval task {}: no transaction is waiting for it", eventType, decision.approvalId());
            return;
        }
        if (EVENT_APPROVED.equals(eventType) && transaction.getStatus() == TransactionStatus.APPROVED) {
            poster.post(transaction.getId(), decision.actorId());
        }
    }

    private static String summaryOf(Transaction t) {
        String summary = t.getType() + " " + t.getTxnRef() + " " + t.getAmount() + " " + t.getCurrency();
        return summary.length() <= 500 ? summary : summary.substring(0, 500);
    }
}
