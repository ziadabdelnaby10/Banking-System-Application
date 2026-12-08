package org.bank.notification.support;

import java.util.Set;
import java.util.UUID;

/**
 * A caller as Identity would describe them in a token. The factory methods use the same role-to-permission
 * mapping as Identity's V10 migration (V10__notification_permissions.sql); if one changes, change the other.
 */
public record TestUser(UUID id, String username, String branchCode, Set<String> roles, Set<String> permissions) {

    public static TestUser admin() {
        return new TestUser(UUID.randomUUID(), "admin", "HQ", Set.of("ADMIN"),
                Set.of("NOTIFICATION_SEND", "NOTIFICATION_VIEW", "NOTIFICATION_RETRY", "NOTIFICATION_TEMPLATE_MANAGE"));
    }

    public static TestUser manager(String branch) {
        return new TestUser(UUID.randomUUID(), "manager-" + branch, branch, Set.of("MANAGER"),
                Set.of("NOTIFICATION_SEND", "NOTIFICATION_VIEW", "NOTIFICATION_RETRY"));
    }

    public static TestUser auditor() {
        return new TestUser(UUID.randomUUID(), "auditor", "HQ", Set.of("AUDITOR"), Set.of("NOTIFICATION_VIEW"));
    }

    public static TestUser teller(String branch) {
        return new TestUser(UUID.randomUUID(), "teller-" + branch, branch, Set.of("TELLER"), Set.of("NOTIFICATION_SEND"));
    }
}
