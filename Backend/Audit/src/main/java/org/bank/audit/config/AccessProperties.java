package org.bank.audit.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Read-side access rules under {@code bank.audit.access} (AU7).
 *
 * @param branchScope  restrict a branch-bound caller to records of their own branch; records without a branch are then
 *                     visible only to branch-bypass roles
 * @param maskIp       hide the last part of the IP address unless the caller holds {@code AUDIT_VIEW_SENSITIVE}
 */
@ConfigurationProperties(prefix = "bank.audit.access")
public record AccessProperties(
        @DefaultValue("false") boolean branchScope,
        @DefaultValue("false") boolean maskIp) {
}
