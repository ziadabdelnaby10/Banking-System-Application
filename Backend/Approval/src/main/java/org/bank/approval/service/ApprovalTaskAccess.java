package org.bank.approval.service;

import lombok.RequiredArgsConstructor;
import org.bank.approval.model.ApprovalTask;
import org.bank.approval.repository.ApprovalTaskRepository;
import org.bank.common.exception.ResourceNotFoundException;
import org.bank.common.security.access.BranchAccessEvaluator;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Loads a task only if the caller may see its branch. Outside the caller's branch it is reported as not found
 * (404, not 403), so ids of other branches cannot be probed.
 */
@Component
@RequiredArgsConstructor
public class ApprovalTaskAccess {

    private final ApprovalTaskRepository tasks;
    private final BranchAccessEvaluator branchAccess;

    public ApprovalTask require(UUID id) {
        ApprovalTask task = tasks.findById(id).orElseThrow(() -> new ResourceNotFoundException("Approval task", id));
        if (!branchAccess.canAccess(task.getBranchCode())) {
            throw new ResourceNotFoundException("Approval task", id);
        }
        return task;
    }
}
