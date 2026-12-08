package org.bank.identity.security.mfa;

import org.bank.common.dto.enums.MfaMethod;
import org.bank.identity.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * DEV/TEST ONLY: writes the code to the log instead of sending an e-mail. It is registered only for the
 * dev and test profiles, so a production deployment without a real channel fails closed
 * (see {@link MfaDeliveryRegistry}) rather than silently logging one-time codes.
 * The Notification service provides the production EMAIL implementation ({@link NotificationMfaCodeDelivery}); when
 * {@code bank.identity.mfa.notification.enabled=true} this logging channel steps aside.
 */
@Component
@Profile({"dev", "test"})
@ConditionalOnProperty(name = "bank.identity.mfa.notification.enabled", havingValue = "false", matchIfMissing = true)
public class LoggingEmailMfaCodeDelivery implements MfaCodeDelivery {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailMfaCodeDelivery.class);

    @Override
    public MfaMethod method() {
        return MfaMethod.EMAIL;
    }

    @Override
    public void deliver(User user, String code, OffsetDateTime expiresAt) {
        log.warn("[DEV ONLY] MFA code for {} <{}>: {} (valid until {})", user.getUsername(), user.getEmail(), code, expiresAt);
    }
}
