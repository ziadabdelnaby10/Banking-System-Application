package org.bank.approval.service;

import org.bank.approval.model.ApprovalTask;
import org.bank.common.security.principal.CurrentUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * AP4/I3: holding {@code APPROVAL_DECIDE} is not enough on its own once {@code bank.approval.per-type-decide.enabled}
 * is on. The checker also needs {@code APPROVAL_DECIDE_<ENTITY_TYPE>} (for example {@code APPROVAL_DECIDE_ACCOUNT}), so
 * authority over account changes does not carry over to transactions or role grants.
 */
@Component
public class DecisionAuthority {

    private final boolean perTypeEnabled;

    public DecisionAuthority(@Value("${bank.approval.per-type-decide.enabled:false}") boolean perTypeEnabled) {
        this.perTypeEnabled = perTypeEnabled;
    }

    /** @throws AccessDeniedException when the caller may not decide tasks of this entity type */
    public void requireMayDecide(ApprovalTask task) {
        if (!perTypeEnabled) {
            return;
        }
        String permission = "APPROVAL_DECIDE_" + task.getEntityType().name();
        if (!CurrentUser.require().hasPermission(permission)) {
            throw new AccessDeniedException("Missing " + permission);
        }
    }
}
