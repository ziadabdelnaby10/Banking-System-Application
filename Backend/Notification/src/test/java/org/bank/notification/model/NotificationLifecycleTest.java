package org.bank.notification.model;

import org.bank.common.dto.enums.NotificationChannel;
import org.bank.common.dto.enums.NotificationStatus;
import org.bank.common.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationLifecycleTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-01-01T10:00:00Z");
    private static final UUID USER = UUID.randomUUID();

    private static Notification queued(boolean sensitive, int maxAttempts) {
        return Notification.queue(null, "T", NotificationChannel.EMAIL, "a@b.com", "s", "secret body", sensitive,
                maxAttempts, "corr", USER, NOW);
    }

    @Test
    void successfulDeliveryEndsSentAndErasesSensitiveBody() {
        Notification n = queued(true, 3);
        n.markSent(NOW.plusSeconds(1));
        assertThat(n.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(n.getAttempts()).isEqualTo(1);
        assertThat(n.getBody()).isNull();
    }

    @Test
    void failuresStayPendingUntilAttemptsRunOut() {
        Notification n = queued(false, 2);
        n.markAttemptFailed("down", true, NOW.plusSeconds(30), NOW);
        assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
        assertThat(n.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(30));
        assertThat(n.isDue(NOW)).isFalse();
        assertThat(n.isDue(NOW.plusSeconds(31))).isTrue();

        n.markAttemptFailed("down", true, NOW.plusSeconds(90), NOW.plusSeconds(31));
        assertThat(n.getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(n.getBody()).isEqualTo("secret body");
    }

    @Test
    void permanentFailureFailsImmediately() {
        Notification n = queued(false, 5);
        n.markAttemptFailed("bad address", false, NOW, NOW);
        assertThat(n.getStatus()).isEqualTo(NotificationStatus.FAILED);
    }

    @Test
    void aLeasedNotificationIsNotDueUntilTheLeaseExpires() {
        Notification n = queued(false, 3);
        n.lease(NOW.plusMinutes(2), NOW);
        assertThat(n.isDue(NOW.plusMinutes(1))).isFalse();
        assertThat(n.isDue(NOW.plusMinutes(3))).isTrue();
    }

    @Test
    void retryResetsAttemptsOnlyForFailedNotifications() {
        Notification n = queued(false, 1);
        assertThatThrownBy(() -> n.retry(NOW, USER)).isInstanceOf(BusinessRuleException.class);
        n.markAttemptFailed("down", true, NOW, NOW);
        n.retry(NOW.plusMinutes(5), USER);
        assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
        assertThat(n.getAttempts()).isZero();
        assertThat(n.getLastError()).isNull();
    }

    @Test
    void aSensitiveNotificationThatFailedCannotBeRetriedBecauseItsContentIsGone() {
        Notification n = queued(true, 1);
        n.markAttemptFailed("down", true, NOW, NOW);
        assertThatThrownBy(() -> n.retry(NOW, USER)).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("erased");
    }

    @Test
    void onlyPendingNotificationsCanBeCancelled() {
        Notification n = queued(true, 3);
        n.cancel(NOW, USER);
        assertThat(n.getStatus()).isEqualTo(NotificationStatus.CANCELLED);
        assertThat(n.getBody()).isNull();
        assertThatThrownBy(() -> n.cancel(NOW, USER)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> n.markSent(NOW)).isInstanceOf(BusinessRuleException.class);
    }
}
