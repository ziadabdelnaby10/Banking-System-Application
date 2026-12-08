package org.bank.audit.support;

import java.util.Set;
import java.util.UUID;

/**
 * A caller as Identity would describe them in a token. The factory methods use the same role-to-permission
 * mapping as Identity's V9 migration (V9__audit_permissions.sql); if one changes, change the other.
 */
public record TestUser(UUID id, String username, String branchCode, Set<String> roles, Set<String> permissions) {

    public static TestUser admin() {
        return new TestUser(UUID.randomUUID(), "admin", "HQ", Set.of("ADMIN"),
                Set.of("AUDIT_RECORD", "AUDIT_VIEW", "AUDIT_VERIFY"));
    }

    public static TestUser auditor() {
        return new TestUser(UUID.randomUUID(), "auditor", "HQ", Set.of("AUDITOR"), Set.of("AUDIT_VIEW", "AUDIT_VERIFY"));
    }

    public static TestUser teller(String branch) {
        return new TestUser(UUID.randomUUID(), "teller-" + branch, branch, Set.of("TELLER"), Set.of());
    }
}
