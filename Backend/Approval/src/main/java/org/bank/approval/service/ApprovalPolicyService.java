package org.bank.approval.service;

import org.bank.common.dto.request.UpdateApprovalPolicyRequest;
import org.bank.common.dto.response.ApprovalPolicyResponse;

import java.util.List;

public interface ApprovalPolicyService {

    List<ApprovalPolicyResponse> list();

    ApprovalPolicyResponse get(String policyCode);

    ApprovalPolicyResponse update(String policyCode, UpdateApprovalPolicyRequest request);

    List<PolicyHistory.Entry> history(String policyCode);
}
