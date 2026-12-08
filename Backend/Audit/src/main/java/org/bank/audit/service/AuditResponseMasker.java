package org.bank.audit.service;

import org.bank.audit.config.AccessProperties;
import org.bank.common.dto.response.AuditLogResponse;
import org.bank.common.security.principal.CurrentUser;
import org.springframework.stereotype.Component;

/** AU7: hides what a plain {@code AUDIT_VIEW} holder does not need, unless they hold {@code AUDIT_VIEW_SENSITIVE}. */
@Component
public class AuditResponseMasker {

    public static final String SENSITIVE_PERMISSION = "AUDIT_VIEW_SENSITIVE";

    private final AccessProperties properties;

    public AuditResponseMasker(AccessProperties properties) {
        this.properties = properties;
    }

    public AuditLogResponse mask(AuditLogResponse response) {
        if (!properties.maskIp() || response.ipAddress() == null || mayViewSensitive()) {
            return response;
        }
        return new AuditLogResponse(response.id(), response.actorId(), response.actorType(), response.action(),
                response.entityType(), response.entityId(), response.payload(), maskIp(response.ipAddress()),
                response.correlationId(), response.sourceService(), response.createdAt(), response.prevHash(),
                response.recordHash(), response.branchCode());
    }

    /** {@code 10.1.2.3} becomes {@code 10.1.2.*}; {@code 2001:db8:1::5} becomes {@code 2001:db8:*}. */
    static String maskIp(String ip) {
        if (ip.contains(":")) {
            String[] groups = ip.split(":");
            return groups.length >= 2 ? groups[0] + ":" + groups[1] + ":*" : "*";
        }
        int lastDot = ip.lastIndexOf('.');
        return lastDot < 0 ? "*" : ip.substring(0, lastDot + 1) + "*";
    }

    private static boolean mayViewSensitive() {
        return CurrentUser.get().map(user -> user.hasPermission(SENSITIVE_PERMISSION)).orElse(false);
    }
}
