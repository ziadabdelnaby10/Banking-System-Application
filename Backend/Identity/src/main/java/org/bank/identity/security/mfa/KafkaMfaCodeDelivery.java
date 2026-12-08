package org.bank.identity.security.mfa;

import org.bank.common.dto.enums.MfaMethod;
import org.bank.identity.model.User;
import org.bank.identity.service.OutboxRecorder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;

/**
 * Production EMAIL delivery: writes an {@code identity.mfa-code-issued} event to the outbox. The relay publishes it to
 * the dedicated {@code bank.identity.mfa.v1} topic (short retention, not read by Audit) and blanks the payload in the
 * outbox table as soon as the broker acknowledges it, so the one-time code is not kept. The Notification service
 * consumes the event and sends the e-mail. Delivery is asynchronous: a Notification outage delays the e-mail instead
 * of failing the login, and an unused code simply expires.
 */
@Component
@ConditionalOnProperty(name = "bank.identity.mfa.notification.enabled", havingValue = "true")
public class KafkaMfaCodeDelivery implements MfaCodeDelivery {

    public static final String MFA_AGGREGATE = "MFA";
    public static final String MFA_CODE_ISSUED = "identity.mfa-code-issued";

    /** Event payload; consumed by Notification, never by Audit. */
    public record MfaCodeIssued(java.util.UUID userId, String email, String code, long minutes, String expiresAt) {
        @Override
        public String toString() {
            return "MfaCodeIssued[userId=" + userId + ", code=***]";
        }
    }

    private final OutboxRecorder outbox;

    public KafkaMfaCodeDelivery(OutboxRecorder outbox) {
        this.outbox = outbox;
    }

    @Override
    public MfaMethod method() {
        return MfaMethod.EMAIL;
    }

    @Override
    @Transactional
    public void deliver(User user, String code, OffsetDateTime expiresAt) {
        long minutes = Math.max(1, Duration.between(OffsetDateTime.now(), expiresAt).plusSeconds(59).toMinutes());
        outbox.record(MFA_AGGREGATE, user.getId(), MFA_CODE_ISSUED,
                new MfaCodeIssued(user.getId(), user.getEmail(), code, minutes, expiresAt.toInstant().toString()));
    }
}
