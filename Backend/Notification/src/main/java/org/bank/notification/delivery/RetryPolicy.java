package org.bank.notification.delivery;

import org.bank.notification.config.NotificationProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Exponential backoff: {@code initial * 2^(attempt-1)}, capped at the configured maximum. */
@Component
public class RetryPolicy {

    private final Duration initialBackoff;
    private final Duration maxBackoff;

    @Autowired
    public RetryPolicy(NotificationProperties properties) {
        this.initialBackoff = properties.dispatch().initialBackoff();
        this.maxBackoff = properties.dispatch().maxBackoff();
    }

    RetryPolicy(Duration initialBackoff, Duration maxBackoff) {
        this.initialBackoff = initialBackoff;
        this.maxBackoff = maxBackoff;
    }

    /** Delay before the next try, given how many attempts have already failed (1 = first failure). */
    public Duration delayAfter(int failedAttempts) {
        int doublings = Math.max(0, Math.min(failedAttempts - 1, 30));
        long millis = initialBackoff.toMillis() << doublings;
        if (millis < 0 || millis > maxBackoff.toMillis()) {
            return maxBackoff;
        }
        return Duration.ofMillis(millis);
    }
}
