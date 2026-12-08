package org.bank.approval.mapper;

import org.bank.approval.model.ApprovalPolicy;
import org.bank.approval.model.ApprovalTask;
import org.bank.common.dto.response.ApprovalPolicyResponse;
import org.bank.common.dto.response.ApprovalTaskResponse;
import org.bank.common.dto.response.ApprovalTaskSummaryResponse;
import org.mapstruct.Mapper;

@Mapper(config = MapStructConfig.class)
public interface ApprovalMapper {

    ApprovalTaskResponse toResponse(ApprovalTask task);

    ApprovalTaskSummaryResponse toSummary(ApprovalTask task);

    ApprovalPolicyResponse toPolicy(ApprovalPolicy policy);
}
