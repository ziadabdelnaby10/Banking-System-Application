package org.bank.approval.service;

import org.bank.approval.repository.ApprovalSearchCriteria;
import org.bank.common.dto.request.CreateApprovalTaskRequest;
import org.bank.common.dto.request.DecideApprovalRequest;
import org.bank.common.dto.response.ApprovalTaskResponse;
import org.bank.common.dto.response.ApprovalTaskSummaryResponse;
import org.bank.common.dto.response.PageResponse;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/** Maker-checker use cases (ADR-005). */
public interface ApprovalService {

    ApprovalTaskResponse create(CreateApprovalTaskRequest request);

    ApprovalTaskResponse approve(UUID taskId, DecideApprovalRequest request);

    ApprovalTaskResponse reject(UUID taskId, DecideApprovalRequest request);

    ApprovalTaskResponse cancel(UUID taskId, DecideApprovalRequest request);

    ApprovalTaskResponse get(UUID taskId);

    PageResponse<ApprovalTaskSummaryResponse> search(ApprovalSearchCriteria criteria, Pageable pageable);

    /** Pending tasks of the caller's branch that the caller did not submit and may therefore decide. */
    PageResponse<ApprovalTaskSummaryResponse> inbox(Pageable pageable);
}
