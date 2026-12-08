package org.bank.approval.service.implementation;

import lombok.RequiredArgsConstructor;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.bank.approval.event.ApprovalEvents;
import org.bank.approval.mapper.ApprovalMapper;
import org.bank.approval.mapper.PageResponses;
import org.bank.approval.model.ApprovalPolicy;
import org.bank.approval.model.ApprovalTask;
import org.bank.approval.repository.ApprovalSearchCriteria;
import org.bank.approval.repository.ApprovalSpecifications;
import org.bank.approval.repository.ApprovalTaskRepository;
import org.bank.approval.service.ApprovalPolicyEvaluator;
import org.bank.approval.service.ApprovalService;
import org.bank.approval.service.ApprovalTaskAccess;
import org.bank.approval.service.DecisionAuthority;
import org.bank.approval.service.OutboxRecorder;
import org.bank.approval.service.RecordFactsVerifier;
import org.springframework.beans.factory.ObjectProvider;
import org.bank.common.dto.enums.ApprovalStatus;
import org.bank.common.dto.request.CreateApprovalTaskRequest;
import org.bank.common.dto.request.DecideApprovalRequest;
import org.bank.common.dto.response.ApprovalTaskResponse;
import org.bank.common.dto.response.ApprovalTaskSummaryResponse;
import org.bank.common.dto.response.PageResponse;
import org.bank.common.error.ErrorCode;
import org.bank.common.exception.BankException;
import org.bank.common.exception.DuplicateResourceException;
import org.bank.common.exception.ResourceNotFoundException;
import org.bank.common.security.access.BranchAccessEvaluator;
import org.bank.common.security.correlation.CorrelationIds;
import org.bank.common.security.principal.CurrentUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Orchestrates the use cases; the rules live in the aggregate ({@link ApprovalTask}) and the policy evaluator.
 * Every state change and its outbox event are written in one transaction (ADR-006).
 *
 * <p>Query budget: create = policy select + duplicate check + insert (task + outbox, JDBC-batched); a decision = 1 select +
 * 1 update + 1 outbox insert; list/inbox = 1 page query + 1 count; get = 1 select.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ApprovalServiceImpl implements ApprovalService {

    private final ApprovalTaskRepository tasks;
    private final ApprovalTaskAccess access;
    private final DecisionAuthority decisionAuthority;
    private final ApprovalPolicyEvaluator policyEvaluator;
    private final OutboxRecorder outbox;
    private final ApprovalMapper mapper;
    private final BranchAccessEvaluator branchAccess;
    private final Clock clock;
    /** Absent when {@code bank.approval.verify-facts.enabled} is false. */
    private final ObjectProvider<RecordFactsVerifier> factsVerifier;
    private final MeterRegistry meters;

    @Override
    @Transactional
    public ApprovalTaskResponse create(CreateApprovalTaskRequest request) {
        if (!branchAccess.canAccess(request.branchCode())) {
            throw new ResourceNotFoundException("Branch", request.branchCode());
        }
        ApprovalPolicy policy = policyEvaluator.requireApprovalNeeded(request);
        factsVerifier.ifAvailable(verifier -> verifier.verify(request));
        if (tasks.existsByEntityTypeAndEntityIdAndActionAndStatus(request.entityType(), request.entityId(),
                request.action(), ApprovalStatus.PENDING)) {
            throw new DuplicateResourceException("A pending approval already exists for " + request.action() + " on "
                    + request.entityType() + " " + request.entityId());
        }
        UUID maker = CurrentUser.require().userId();
        ApprovalTask task = tasks.save(ApprovalTask.open(policy.getPolicyCode(), request.entityType(), request.entityId(),
                request.action(), request.branchCode(), request.amount(), request.currency(), blankToNull(request.summary()),
                maker, CorrelationIds.current(), now()));
        outbox.record(ApprovalEvents.AGGREGATE, task.getId(), ApprovalEvents.CREATED, ApprovalEvents.payloadOf(task, maker));
        log.info("AUDIT approval-created actor={} task={} policy={} entity={}:{}", maker, task.getId(),
                task.getPolicyCode(), task.getEntityType(), task.getEntityId());
        return mapper.toResponse(task);
    }

    @Override
    @Transactional
    public ApprovalTaskResponse approve(UUID taskId, DecideApprovalRequest request) {
        UUID checker = CurrentUser.require().userId();
        ApprovalTask task = access.require(taskId);
        decisionAuthority.requireMayDecide(task);
        task.approve(checker, request.reason().trim(), now());
        return recorded(task, checker, ApprovalEvents.APPROVED);
    }

    @Override
    @Transactional
    public ApprovalTaskResponse reject(UUID taskId, DecideApprovalRequest request) {
        UUID checker = CurrentUser.require().userId();
        ApprovalTask task = access.require(taskId);
        decisionAuthority.requireMayDecide(task);
        task.reject(checker, request.reason().trim(), now());
        return recorded(task, checker, ApprovalEvents.REJECTED);
    }

    @Override
    @Transactional
    public ApprovalTaskResponse cancel(UUID taskId, DecideApprovalRequest request) {
        UUID actor = CurrentUser.require().userId();
        ApprovalTask task = access.require(taskId);
        task.cancel(actor, request.reason().trim(), now());
        return recorded(task, actor, ApprovalEvents.CANCELLED);
    }

    @Override
    public ApprovalTaskResponse get(UUID taskId) {
        return mapper.toResponse(access.require(taskId));
    }

    @Override
    public PageResponse<ApprovalTaskSummaryResponse> search(ApprovalSearchCriteria criteria, Pageable pageable) {
        if (criteria.from() != null && criteria.to() != null && !criteria.from().isBefore(criteria.to())) {
            throw new BankException(ErrorCode.BAD_REQUEST, "'from' must be before 'to'");
        }
        String branch = branchAccess.restrictedBranch().orElse(null);
        Page<ApprovalTask> page = tasks.findAll(ApprovalSpecifications.matching(criteria, branch), pageable);
        return PageResponses.from(page, mapper::toSummary);
    }

    @Override
    public PageResponse<ApprovalTaskSummaryResponse> inbox(Pageable pageable) {
        String branch = branchAccess.restrictedBranch().orElse(null);
        UUID caller = CurrentUser.require().userId();
        Page<ApprovalTask> page = tasks.findAll(ApprovalSpecifications.inbox(branch, caller), pageable);
        return PageResponses.from(page, mapper::toSummary);
    }

    private ApprovalTaskResponse recorded(ApprovalTask task, UUID actor, String eventType) {
        outbox.record(ApprovalEvents.AGGREGATE, task.getId(), eventType, ApprovalEvents.payloadOf(task, actor));
        log.info("AUDIT {} actor={} task={} entity={}:{}", eventType, actor, task.getId(), task.getEntityType(),
                task.getEntityId());
        meters.counter("bank.approval.decisions", "event", eventType, "policy", task.getPolicyCode()).increment();
        return mapper.toResponse(task);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
