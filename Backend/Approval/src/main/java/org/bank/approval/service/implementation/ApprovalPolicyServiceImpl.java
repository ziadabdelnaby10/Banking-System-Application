package org.bank.approval.service.implementation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bank.approval.mapper.ApprovalMapper;
import org.bank.approval.model.ApprovalPolicy;
import org.bank.approval.repository.ApprovalPolicyRepository;
import org.bank.approval.service.ApprovalPolicyService;
import org.bank.approval.service.PolicyHistory;
import org.bank.common.dto.request.UpdateApprovalPolicyRequest;
import org.bank.common.dto.response.ApprovalPolicyResponse;
import org.bank.common.exception.ResourceNotFoundException;
import org.bank.common.security.principal.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ApprovalPolicyServiceImpl implements ApprovalPolicyService {

    private final ApprovalPolicyRepository policies;
    private final ApprovalMapper mapper;
    private final Clock clock;
    private final PolicyHistory history;

    @Override
    public List<PolicyHistory.Entry> history(String policyCode) {
        require(policyCode);
        return history.list(policyCode);
    }

    @Override
    public List<ApprovalPolicyResponse> list() {
        return policies.findAllByOrderByPolicyCodeAsc().stream().map(mapper::toPolicy).toList();
    }

    @Override
    public ApprovalPolicyResponse get(String policyCode) {
        return mapper.toPolicy(require(policyCode));
    }

    @Override
    @Transactional
    public ApprovalPolicyResponse update(String policyCode, UpdateApprovalPolicyRequest request) {
        ApprovalPolicy policy = require(policyCode);
        PolicyHistory.Entry before = PolicyHistory.snapshot(policy);
        OffsetDateTime now = OffsetDateTime.now(clock);
        policy.update(request.description(), request.thresholdAmount(), request.requiresChecker(), request.enabled(), now);
        history.record(before, policy, CurrentUser.require().userId(), now);
        log.info("AUDIT approval-policy-updated actor={} policy={} enabled={} threshold={}",
                CurrentUser.require().userId(), policyCode, policy.isEnabled(), policy.getThresholdAmount());
        return mapper.toPolicy(policy);
    }

    private ApprovalPolicy require(String policyCode) {
        return policies.findByPolicyCode(policyCode)
                .orElseThrow(() -> new ResourceNotFoundException("Approval policy", policyCode));
    }
}
