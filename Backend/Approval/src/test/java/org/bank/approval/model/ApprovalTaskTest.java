package org.bank.approval.model;

import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.enums.ApprovalStatus;
import org.bank.common.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApprovalTaskTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-01-01T10:00:00Z");

    private final UUID maker = UUID.randomUUID();
    private final UUID checker = UUID.randomUUID();

    private ApprovalTask pending() {
        return ApprovalTask.open("ACCOUNT_FREEZE", ApprovalEntityType.ACCOUNT, UUID.randomUUID(), ApprovalAction.FREEZE,
                "BR001", null, null, null, maker, "corr-1", NOW);
    }

    @Test
    void newTasksArePending() {
        ApprovalTask task = pending();

        assertThat(task.getStatus()).isEqualTo(ApprovalStatus.PENDING);
        assertThat(task.getCheckerId()).isNull();
        assertThat(task.getDecidedAt()).isNull();
    }

    @Test
    void aDifferentCheckerCanApproveAndRecordsTheDecision() {
        ApprovalTask task = pending();

        task.approve(checker, "Looks fine", NOW.plusMinutes(5));

        assertThat(task.getStatus()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(task.getCheckerId()).isEqualTo(checker);
        assertThat(task.getReason()).isEqualTo("Looks fine");
        assertThat(task.getDecidedAt()).isEqualTo(NOW.plusMinutes(5));
    }

    @Test
    void aDifferentCheckerCanReject() {
        ApprovalTask task = pending();

        task.reject(checker, "Not justified", NOW);

        assertThat(task.getStatus()).isEqualTo(ApprovalStatus.REJECTED);
    }

    @Test
    void theMakerCannotDecideTheirOwnTask() {
        ApprovalTask task = pending();

        assertThatThrownBy(() -> task.approve(maker, "self approval", NOW)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> task.reject(maker, "self rejection", NOW)).isInstanceOf(BusinessRuleException.class);
        assertThat(task.getStatus()).isEqualTo(ApprovalStatus.PENDING);
    }

    @Test
    void aDecidedTaskCannotChangeAgain() {
        ApprovalTask task = pending();
        task.approve(checker, "ok", NOW);

        assertThatThrownBy(() -> task.reject(UUID.randomUUID(), "changed my mind", NOW))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> task.cancel(maker, "withdraw", NOW)).isInstanceOf(BusinessRuleException.class);
        assertThat(task.getStatus()).isEqualTo(ApprovalStatus.APPROVED);
    }

    @Test
    void onlyTheMakerCanCancelAPendingTask() {
        ApprovalTask task = pending();

        assertThatThrownBy(() -> task.cancel(checker, "not mine", NOW)).isInstanceOf(BusinessRuleException.class);

        task.cancel(maker, "No longer needed", NOW);

        assertThat(task.getStatus()).isEqualTo(ApprovalStatus.CANCELLED);
        assertThat(task.getCheckerId()).isNull();
    }

    @Test
    void policyThresholdIsInclusiveAndNoThresholdAlwaysApplies() {
        ApprovalPolicy none = new ApprovalPolicy();
        ApprovalPolicy limited = new ApprovalPolicy();
        limited.update("transfers", new BigDecimal("50000.00"), true, true, NOW);

        assertThat(none.appliesTo(null)).isTrue();
        assertThat(limited.appliesTo(new BigDecimal("49999.99"))).isFalse();
        assertThat(limited.appliesTo(new BigDecimal("50000.00"))).isTrue();
        assertThat(limited.appliesTo(null)).isFalse();
    }
}
