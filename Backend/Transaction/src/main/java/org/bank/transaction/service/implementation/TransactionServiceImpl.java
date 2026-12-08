package org.bank.transaction.service.implementation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.dto.enums.TransactionType;
import org.bank.common.dto.request.CashDepositRequest;
import org.bank.common.dto.request.CashWithdrawalRequest;
import org.bank.common.dto.request.InternalTransferRequest;
import org.bank.common.dto.request.TransactionDecisionRequest;
import org.bank.common.dto.response.PageResponse;
import org.bank.common.dto.response.TransactionResponse;
import org.bank.common.dto.response.TransactionStatusHistoryResponse;
import org.bank.common.dto.response.TransactionSummaryResponse;
import org.bank.common.exception.BusinessRuleException;
import org.bank.common.exception.DuplicateResourceException;
import org.bank.common.security.access.BranchAccessEvaluator;
import org.bank.common.security.principal.CurrentUser;
import org.bank.transaction.mapper.PageResponses;
import org.bank.transaction.mapper.TransactionMapper;
import org.bank.transaction.model.Transaction;
import org.bank.transaction.repository.TransactionRepository;
import org.bank.transaction.repository.TransactionSearchCriteria;
import org.bank.transaction.repository.TransactionSpecifications;
import org.bank.transaction.repository.TransactionStatusHistoryRepository;
import org.bank.common.dto.dto.AccountInfo;
import org.bank.transaction.service.AccountValidator;
import org.bank.transaction.service.IdempotencyService;
import org.bank.common.dto.dto.NewTransaction;
import org.bank.transaction.service.RequestFingerprint;
import org.bank.transaction.service.TransactionAccess;
import org.bank.common.dto.dto.TransactionOutcome;
import org.bank.transaction.service.TransactionPoster;
import org.bank.transaction.service.TransactionApprovalFlow;
import org.bank.transaction.service.TransactionService;
import org.bank.transaction.service.TransactionWorkflow;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Orchestrates the use cases; the rules live in the collaborators (policies, the aggregate, the workflow). Not
 * transactional as a whole on purpose: remote calls (Account, Ledger) must not run inside a database transaction.
 *
 * <p>Query budget: create = 1 idempotency lookup + validation calls + sequence + inserts (transaction, 2 history rows,
 * 2 outbox rows, key; JDBC-batched) + 1 daily-sum aggregate; posting adds 2 selects and 1 update + history/outbox;
 * list = 1 page query + 1 count; get = 1 select; history = 2 selects.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TransactionServiceImpl implements TransactionService {

    private static final Set<TransactionStatus> LIVE_REVERSAL_STATUSES = EnumSet.of(TransactionStatus.DRAFT,
            TransactionStatus.PENDING_APPROVAL, TransactionStatus.APPROVED, TransactionStatus.POSTED);

    private final TransactionWorkflow workflow;
    private final TransactionPoster poster;
    private final TransactionApprovalFlow approvalFlow;
    private final TransactionAccess access;
    private final AccountValidator accountValidator;
    private final IdempotencyService idempotency;
    private final RequestFingerprint fingerprint;
    private final TransactionRepository transactions;
    private final TransactionStatusHistoryRepository historyRepository;
    private final TransactionMapper mapper;
    private final BranchAccessEvaluator branchAccess;

    @Override
    public TransactionOutcome transfer(String key, InternalTransferRequest request) {
        if (request.fromAccountId().equals(request.toAccountId())) {
            throw new BusinessRuleException("Source and destination accounts must differ");
        }
        String hash = fingerprint.of(TransactionType.TRANSFER, request.fromAccountId(), request.toAccountId(),
                request.amount(), request.currency(), request.description());
        return create(key, hash, () -> {
            AccountInfo from = accountValidator.requireUsable(request.fromAccountId(), request.currency());
            AccountInfo to = accountValidator.requireUsable(request.toAccountId(), request.currency());
            return new NewTransaction(TransactionType.TRANSFER, request.amount(), request.currency(), from.id(), to.id(),
                    from.branchCode(), blankToNull(request.description()), null, null);
        });
    }

    @Override
    public TransactionOutcome deposit(String key, CashDepositRequest request) {
        String hash = fingerprint.of(TransactionType.DEPOSIT, request.accountId(), request.amount(), request.currency(),
                request.description());
        return create(key, hash, () -> {
            AccountInfo account = accountValidator.requireUsable(request.accountId(), request.currency());
            return new NewTransaction(TransactionType.DEPOSIT, request.amount(), request.currency(), null, account.id(),
                    account.branchCode(), blankToNull(request.description()), null, null);
        });
    }

    @Override
    public TransactionOutcome withdraw(String key, CashWithdrawalRequest request) {
        String hash = fingerprint.of(TransactionType.WITHDRAWAL, request.accountId(), request.amount(), request.currency(),
                request.description());
        return create(key, hash, () -> {
            AccountInfo account = accountValidator.requireUsable(request.accountId(), request.currency());
            return new NewTransaction(TransactionType.WITHDRAWAL, request.amount(), request.currency(), account.id(), null,
                    account.branchCode(), blankToNull(request.description()), null, null);
        });
    }

    @Override
    public TransactionOutcome reverse(String key, UUID transactionId, TransactionDecisionRequest request) {
        String hash = fingerprint.of(TransactionType.REVERSAL, transactionId, request.reason());
        return create(key, hash, () -> {
            Transaction original = access.require(transactionId);
            if (original.getStatus() != TransactionStatus.POSTED) {
                throw new BusinessRuleException("Only POSTED transactions can be reversed");
            }
            if (original.getType() == TransactionType.REVERSAL) {
                throw new BusinessRuleException("A reversal cannot be reversed");
            }
            if (transactions.existsByReversalOfAndStatusIn(transactionId, LIVE_REVERSAL_STATUSES)) {
                throw new DuplicateResourceException("Transaction " + original.getTxnRef() + " is already reversed");
            }
            // The opposite movement: what was credited is debited and vice versa.
            return new NewTransaction(TransactionType.REVERSAL, original.getAmount(), original.getCurrency(),
                    original.getToAccountId(), original.getFromAccountId(), original.getBranchCode(),
                    "Reversal of " + original.getTxnRef(), original.getId(), request.reason().trim());
        });
    }

    @Override
    public TransactionResponse approve(UUID transactionId, TransactionDecisionRequest request) {
        requireLocalDecisions();
        Transaction approved = workflow.approve(transactionId, request.reason().trim());
        return mapper.toResponse(poster.post(approved.getId()));
    }

    @Override
    public TransactionResponse reject(UUID transactionId, TransactionDecisionRequest request) {
        requireLocalDecisions();
        return mapper.toResponse(workflow.reject(transactionId, request.reason().trim()));
    }

    @Override
    public TransactionResponse retry(UUID transactionId) {
        Transaction ready = workflow.prepareRetry(transactionId);
        return mapper.toResponse(poster.post(ready.getId()));
    }

    @Override
    @Transactional(readOnly = true)
    public TransactionResponse get(UUID transactionId) {
        return mapper.toResponse(access.require(transactionId));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TransactionSummaryResponse> search(TransactionSearchCriteria criteria, Pageable pageable) {
        if (criteria.from() != null && criteria.to() != null && !criteria.from().isBefore(criteria.to())) {
            throw new org.bank.common.exception.BankException(org.bank.common.error.ErrorCode.BAD_REQUEST,
                    "'from' must be before 'to'");
        }
        String branch = branchAccess.restrictedBranch().orElse(null);
        Page<Transaction> page = transactions.findAll(TransactionSpecifications.matching(criteria, branch), pageable);
        return PageResponses.from(page, mapper::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TransactionStatusHistoryResponse> history(UUID transactionId) {
        access.require(transactionId);
        return historyRepository.findByTransactionIdOrderByChangedAtAscIdAsc(transactionId).stream()
                .map(mapper::toHistory)
                .toList();
    }

    /**
     * Replay check first (so a replay never depends on today's account state), then validation, then one short
     * transaction, then posting when no checker is needed.
     */
    private TransactionOutcome create(String key, String requestHash, Supplier<NewTransaction> request) {
        UUID actor = CurrentUser.require().userId();
        var replay = idempotency.findReplay(actor, key, requestHash);
        if (replay.isPresent()) {
            return new TransactionOutcome(mapper.toResponse(access.require(replay.get())), false);
        }

        Transaction transaction = workflow.submit(request.get(), key, requestHash);
        log.info("AUDIT transaction-created actor={} ref={} type={} status={}", actor, transaction.getTxnRef(),
                transaction.getType(), transaction.getStatus());
        if (transaction.getStatus() == TransactionStatus.PENDING_APPROVAL && approvalFlow.enabled()) {
            transaction = approvalFlow.request(transaction);
        }
        if (transaction.getStatus() == TransactionStatus.APPROVED) {
            transaction = poster.post(transaction.getId());
        }
        return new TransactionOutcome(mapper.toResponse(transaction), true);
    }

    /** With the Approval service in charge, decisions arrive as events; the local endpoints would bypass it. */
    private void requireLocalDecisions() {
        if (approvalFlow.enabled()) {
            throw new BusinessRuleException("Decisions are made in the Approval service (approve or reject the approval task)");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
