package org.bank.account.service;

import org.bank.common.dto.response.AccountResponse;

import java.util.UUID;

/**
 * Outcome of a freeze, unfreeze or close request. {@code approvalTaskId} is null when the change was applied
 * immediately; otherwise the account is unchanged and the task is waiting for a checker.
 */
public record StatusChangeResult(AccountResponse account, UUID approvalTaskId) {

    public boolean pendingApproval() {
        return approvalTaskId != null;
    }
}
