package org.bank.notification.service;

import org.bank.common.exception.ResourceNotFoundException;
import org.bank.common.security.access.BranchAccessEvaluator;
import org.bank.notification.model.Notification;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * N13: with {@code bank.notification.access.branch-scope=true} a branch-bound caller sees only notifications of their
 * own branch. A notification with no branch, or of another branch, is reported as not found (404, not 403).
 */
@Component
public class NotificationBranchScope {

    private final BranchAccessEvaluator branchAccess;
    private final boolean enabled;

    public NotificationBranchScope(BranchAccessEvaluator branchAccess,
                                   @Value("${bank.notification.access.branch-scope:false}") boolean enabled) {
        this.branchAccess = branchAccess;
        this.enabled = enabled;
    }

    /** @return the branch a query must be filtered by, or null when the caller may see every branch */
    public String restrictedBranch() {
        return enabled ? branchAccess.restrictedBranch().orElse(null) : null;
    }

    /** @throws ResourceNotFoundException when the caller may not see this notification */
    public void require(Notification notification) {
        String restricted = restrictedBranch();
        if (restricted != null && !restricted.equalsIgnoreCase(notification.getBranchCode())) {
            throw new ResourceNotFoundException("Notification", notification.getId());
        }
    }
}
