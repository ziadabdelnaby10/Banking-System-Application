package org.bank.account.service;

import lombok.extern.slf4j.Slf4j;
import org.bank.account.model.Account;
import org.bank.account.model.AccountStatusRequest;
import org.bank.account.repository.AccountRepository;
import org.bank.account.repository.AccountStatusRequestRepository;
import org.bank.account.model.AccountStatusRequestState;
import org.bank.common.dto.dto.ApprovalDecision;
import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.request.ChangeAccountStatusRequest;
import org.bank.common.dto.request.CreateApprovalTaskRequest;
import org.bank.common.exception.BusinessRuleException;
import org.bank.common.exception.DuplicateResourceException;
import org.bank.common.security.correlation.CorrelationIds;
import org.bank.common.security.principal.CurrentUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Maker-checker for freeze, unfreeze and close (ADR-005).
 *
 * <p>Disabled ({@code bank.account.approval.enabled=false}, the default): the change is applied at once. Enabled: the
 * request is validated, submitted to the Approval service and stored as PENDING; the account is changed only when the
 * {@code approval.approved} event arrives ({@link #onDecision}). The maker can never be the checker: Approval enforces it.
 */
@Slf4j
@Service
public class AccountStatusWorkflow {

    static final String EVENT_APPROVED = "approval.approved";
    static final String EVENT_REJECTED = "approval.rejected";
    static final String EVENT_CANCELLED = "approval.cancelled";
    static final String EVENT_EXPIRED = "approval.expired";

    private final AccountService accounts;
    private final AccountLookup accountLookup;
    private final AccountRepository accountRepository;
    private final AccountStatusRequestRepository requests;
    private final org.springframework.beans.factory.ObjectProvider<ApprovalGateway> approvalGateway;
    private final Clock clock;
    private final boolean approvalEnabled;

    public AccountStatusWorkflow(AccountService accounts, AccountLookup accountLookup, AccountRepository accountRepository,
                                 AccountStatusRequestRepository requests,
                                 org.springframework.beans.factory.ObjectProvider<ApprovalGateway> approvalGateway,
                                 Clock clock, @Value("${bank.account.approval.enabled:false}") boolean approvalEnabled) {
        this.accounts = accounts;
        this.accountLookup = accountLookup;
        this.accountRepository = accountRepository;
        this.requests = requests;
        this.approvalGateway = approvalGateway;
        this.clock = clock;
        this.approvalEnabled = approvalEnabled;
    }

    @Transactional
    public StatusChangeResult freeze(UUID accountId, ChangeAccountStatusRequest request) {
        return approvalEnabled ? request(accountId, ApprovalAction.FREEZE, request)
                : new StatusChangeResult(accounts.freeze(accountId, request), null);
    }

    @Transactional
    public StatusChangeResult unfreeze(UUID accountId, ChangeAccountStatusRequest request) {
        return approvalEnabled ? request(accountId, ApprovalAction.UNFREEZE, request)
                : new StatusChangeResult(accounts.unfreeze(accountId, request), null);
    }

    @Transactional
    public StatusChangeResult close(UUID accountId, ChangeAccountStatusRequest request) {
        return approvalEnabled ? request(accountId, ApprovalAction.CLOSE, request)
                : new StatusChangeResult(accounts.close(accountId, request), null);
    }

    private StatusChangeResult request(UUID accountId, ApprovalAction action, ChangeAccountStatusRequest request) {
        Account account = accountLookup.requireVisible(accountId);
        // Refuse an impossible change now rather than after a checker has spent time on it.
        switch (action) {
            case FREEZE -> account.requireCanFreeze();
            case UNFREEZE -> account.requireCanUnfreeze();
            default -> account.requireCanClose();
        }
        if (requests.existsByAccountIdAndState(accountId, AccountStatusRequestState.PENDING)) {
            throw new DuplicateResourceException("A status change for this account is already awaiting approval");
        }
        ApprovalGateway gateway = approvalGateway.getIfAvailable();
        if (gateway == null) {
            throw new IllegalStateException("bank.account.approval.enabled is true but no ApprovalGateway is configured");
        }

        String reason = request.reason().trim();
        UUID maker = CurrentUser.require().userId();
        CreateApprovalTaskRequest task = new CreateApprovalTaskRequest(policyFor(action), ApprovalEntityType.ACCOUNT,
                accountId, action, account.getBranchCode(), null, null, summaryOf(action, account, reason));
        UUID taskId;
        try {
            taskId = gateway.submit(task);
        } catch (DuplicateResourceException duplicate) {
            // No local request is pending (checked above), so a pending task of this maker is an orphan from a
            // submit whose response was lost: adopt it instead of leaving the account blocked.
            taskId = gateway.findPendingTask(ApprovalEntityType.ACCOUNT, accountId, action, maker).orElseThrow(() -> duplicate);
            log.warn("Adopted orphan approval task {} for account {}", taskId, accountId);
        }
        try {
            requests.saveAndFlush(AccountStatusRequest.open(accountId, action, reason, maker, taskId,
                    CorrelationIds.current(), OffsetDateTime.now(clock)));
        } catch (RuntimeException e) {
            // The task exists but we cannot track it: withdraw it so a checker does not decide something nobody applies.
            gateway.cancel(taskId, "Request could not be recorded by the account service");
            throw e;
        }
        log.info("AUDIT account-status-requested actor={} account={} action={} task={}", maker, accountId, action, taskId);
        return new StatusChangeResult(accounts.get(accountId), taskId);
    }

    /**
     * Handles an {@code approval.*} event. Idempotent: only a PENDING request is acted on, so redeliveries and
     * decisions for tasks this service did not create are ignored.
     */
    @Transactional
    public void onDecision(String eventType, ApprovalDecision decision) {
        if (decision.entityType() != ApprovalEntityType.ACCOUNT) {
            return;
        }
        AccountStatusRequest request = requests.findByApprovalTaskIdForUpdate(decision.approvalId()).orElse(null);
        if (request == null) {
            log.warn("Ignoring {} for approval task {}: no account status request is waiting for it", eventType,
                    decision.approvalId());
            return;
        }
        if (!request.isPending()) {
            log.debug("Approval task {} already handled ({})", decision.approvalId(), request.getState());
            return;
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        String note = decision.reason();
        switch (eventType) {
            case EVENT_APPROVED -> apply(request, decision, now);
            case EVENT_REJECTED -> request.markRejected(note, now);
            case EVENT_CANCELLED, EVENT_EXPIRED -> request.markCancelled(note, now);
            default -> log.debug("Ignoring approval event {}", eventType);
        }
    }

    private void apply(AccountStatusRequest request, ApprovalDecision decision, OffsetDateTime now) {
        Account account = accountRepository.findById(request.getAccountId()).orElse(null);
        if (account == null) {
            request.markFailed("Account no longer exists", now);
            return;
        }
        try {
            // Checked here, outside any transactional proxy, so a refusal cannot mark the surrounding transaction rollback-only.
            switch (request.getAction()) {
                case FREEZE -> account.requireCanFreeze();
                case UNFREEZE -> account.requireCanUnfreeze();
                default -> account.requireCanClose();
            }
        } catch (BusinessRuleException e) {
            log.warn("Approved {} on account {} could not be applied: {}", request.getAction(), account.getId(), e.getMessage());
            request.markFailed("Approved but not applicable any more: " + e.getMessage(), now);
            return;
        }
        String suffix = " (approved by " + decision.actorId() + ")";
        String reason = request.getReason();
        if (reason.length() + suffix.length() > 500) {
            reason = reason.substring(0, 500 - suffix.length());
        }
        accounts.applyApprovedStatusChange(account.getId(), request.getAction(), reason + suffix, request.getRequestedBy());
        request.markApplied("Approved by " + decision.actorId(), now);
    }

    private static String policyFor(ApprovalAction action) {
        return action == ApprovalAction.CLOSE ? "ACCOUNT_CLOSE" : "ACCOUNT_FREEZE";
    }

    private static String summaryOf(ApprovalAction action, Account account, String reason) {
        String summary = action + " account " + account.getAccountNo() + ": " + reason;
        return summary.length() <= 500 ? summary : summary.substring(0, 500);
    }
}
