package org.bank.approval.service;

import lombok.RequiredArgsConstructor;
import org.bank.approval.model.ApprovalPolicy;
import org.bank.approval.repository.ApprovalPolicyRepository;
import org.bank.common.dto.request.CreateApprovalTaskRequest;
import org.bank.common.exception.BusinessRuleException;
import org.bank.common.exception.ResourceNotFoundException;
import org.springframework.stereotype.Component;

/** Decides whether a submitted operation really needs a checker, according to its policy. */
@Component
@RequiredArgsConstructor
public class ApprovalPolicyEvaluator {

    private final ApprovalPolicyRepository policies;

    /** Returns the policy when the request needs approval; otherwise explains why it does not. */
    public ApprovalPolicy requireApprovalNeeded(CreateApprovalTaskRequest request) {
        ApprovalPolicy policy = policies.findByPolicyCode(request.policyCode())
                .orElseThrow(() -> new ResourceNotFoundException("Approval policy", request.policyCode()));
        if (!policy.isEnabled() || !policy.isRequiresChecker()) {
            throw new BusinessRuleException("Policy " + policy.getPolicyCode() + " does not require approval");
        }
        if (policy.hasThreshold()) {
            if (request.amount() == null || request.currency() == null) {
                throw new BusinessRuleException("Policy " + policy.getPolicyCode() + " needs an amount and a currency");
            }
            if (!policy.appliesTo(request.amount())) {
                throw new BusinessRuleException("The amount is below the approval threshold of policy "
                        + policy.getPolicyCode());
            }
        }
        return policy;
    }
}
