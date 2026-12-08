package org.bank.approval.service;

import lombok.RequiredArgsConstructor;
import org.bank.approval.model.ApprovalPolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Append-only record of approval policy edits (AP7). */
@Component
@RequiredArgsConstructor
public class PolicyHistory {

    public record Entry(String policyCode, UUID changedBy, OffsetDateTime changedAt,
                        BigDecimal oldThreshold, BigDecimal newThreshold,
                        boolean oldRequiresChecker, boolean newRequiresChecker,
                        boolean oldEnabled, boolean newEnabled,
                        String oldDescription, String newDescription) { }

    private final JdbcTemplate jdbc;

    public void record(Entry before, ApprovalPolicy after, UUID actor, OffsetDateTime at) {
        jdbc.update("""
                insert into approval_policy_history (policy_code, changed_by, changed_at,
                    old_threshold, new_threshold, old_requires_checker, new_requires_checker,
                    old_enabled, new_enabled, old_description, new_description)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                after.getPolicyCode(), actor, at,
                before.newThreshold(), after.getThresholdAmount(),
                before.newRequiresChecker(), after.isRequiresChecker(),
                before.newEnabled(), after.isEnabled(),
                before.newDescription(), after.getDescription());
    }

    /** Snapshot of the policy as it is now, to be passed to record() before the policy is changed. */
    public static Entry snapshot(ApprovalPolicy policy) {
        return new Entry(policy.getPolicyCode(), null, null, null, policy.getThresholdAmount(), false,
                policy.isRequiresChecker(), false, policy.isEnabled(), null, policy.getDescription());
    }

    public List<Entry> list(String policyCode) {
        return jdbc.query("select * from approval_policy_history where policy_code = ? order by id desc",
                (rs, n) -> new Entry(rs.getString("policy_code"), rs.getObject("changed_by", UUID.class),
                        rs.getObject("changed_at", OffsetDateTime.class),
                        rs.getBigDecimal("old_threshold"), rs.getBigDecimal("new_threshold"),
                        rs.getBoolean("old_requires_checker"), rs.getBoolean("new_requires_checker"),
                        rs.getBoolean("old_enabled"), rs.getBoolean("new_enabled"),
                        rs.getString("old_description"), rs.getString("new_description")),
                policyCode);
    }
}
