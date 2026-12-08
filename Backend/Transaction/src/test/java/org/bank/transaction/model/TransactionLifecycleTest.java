package org.bank.transaction.model;

import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.dto.enums.TransactionType;
import org.bank.common.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransactionLifecycleTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-11-23T10:00:00Z");
    private final UUID maker = UUID.randomUUID();
    private final UUID checker = UUID.randomUUID();

    private Transaction draft() {
        return Transaction.draft("TXN-2026-00000001", TransactionType.TRANSFER, new BigDecimal("100.00"), "EGP",
                UUID.randomUUID(), UUID.randomUUID(), "BR001", null, null, "corr", maker, NOW);
    }

    @Test
    void submitGoesToPendingApprovalOrDirectlyToApproved() {
        Transaction needsChecker = draft();
        needsChecker.submit(true, NOW);
        Transaction autoApproved = draft();
        autoApproved.submit(false, NOW);

        assertThat(needsChecker.getStatus()).isEqualTo(TransactionStatus.PENDING_APPROVAL);
        assertThat(autoApproved.getStatus()).isEqualTo(TransactionStatus.APPROVED);
    }

    @Test
    void checkerApprovalThenPostingIsTheHappyPath() {
        Transaction t = draft();
        t.submit(true, NOW);
        t.approve(checker, NOW);
        UUID batch = UUID.randomUUID();
        t.markPosted(batch, NOW);

        assertThat(t.getStatus()).isEqualTo(TransactionStatus.POSTED);
        assertThat(t.getApprovedBy()).isEqualTo(checker);
        assertThat(t.getLedgerBatchId()).isEqualTo(batch);
        assertThat(t.getPostedAt()).isEqualTo(NOW);
    }

    @Test
    void makerCannotApproveOrRejectOwnTransaction() {
        Transaction t = draft();
        t.submit(true, NOW);

        assertThatThrownBy(() -> t.approve(maker, NOW)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> t.reject(maker, NOW)).isInstanceOf(BusinessRuleException.class);
        assertThat(t.getStatus()).isEqualTo(TransactionStatus.PENDING_APPROVAL);
    }

    @Test
    void failedPostingCanBeRetriedAndKeepsNoStaleFailureOnSuccess() {
        Transaction t = draft();
        t.submit(false, NOW);
        t.markFailed("Insufficient funds", NOW);
        assertThat(t.getFailureReason()).isEqualTo("Insufficient funds");

        t.retry(NOW);
        t.markPosted(UUID.randomUUID(), NOW);

        assertThat(t.getStatus()).isEqualTo(TransactionStatus.POSTED);
        assertThat(t.getFailureReason()).isNull();
    }

    @Test
    void terminalStatesCannotMove() {
        Transaction rejected = draft();
        rejected.submit(true, NOW);
        rejected.reject(checker, NOW);
        Transaction posted = draft();
        posted.submit(false, NOW);
        posted.markPosted(UUID.randomUUID(), NOW);

        assertThatThrownBy(() -> rejected.approve(checker, NOW)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> posted.markFailed("x", NOW)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> posted.retry(NOW)).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void cannotSkipApproval() {
        Transaction t = draft();
        assertThatThrownBy(() -> t.markPosted(UUID.randomUUID(), NOW)).isInstanceOf(BusinessRuleException.class);
    }
}
