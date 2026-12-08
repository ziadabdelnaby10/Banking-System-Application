package org.bank.approval.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.bank.common.util.UuidV7Generator;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Rule that decides whether an operation needs a checker: a threshold (or none) and two switches. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "approval_policies")
public class ApprovalPolicy {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "policy_code", nullable = false, updatable = false, length = 80)
    private String policyCode;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "threshold_amount", precision = 19, scale = 2)
    private BigDecimal thresholdAmount;

    @Column(name = "requires_checker", nullable = false)
    private boolean requiresChecker;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public void update(String description, BigDecimal thresholdAmount, boolean requiresChecker, boolean enabled,
                       OffsetDateTime now) {
        this.description = description;
        this.thresholdAmount = thresholdAmount;
        this.requiresChecker = requiresChecker;
        this.enabled = enabled;
        this.updatedAt = now;
    }

    public boolean hasThreshold() {
        return thresholdAmount != null;
    }

    /** True when the amount reaches the threshold; a policy without a threshold always applies. */
    public boolean appliesTo(BigDecimal amount) {
        return !hasThreshold() || (amount != null && amount.compareTo(thresholdAmount) >= 0);
    }

    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = UuidV7Generator.generateUUIDV7();
        }
    }
}
