package org.bank.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Notification settings under {@code bank.notification}.
 *
 * @param fromAddress sender address of outgoing email
 * @param maxAttempts delivery attempts before a notification becomes FAILED
 * @param dispatch    settings of the background delivery worker
 */
@ConfigurationProperties(prefix = "bank.notification")
public record NotificationProperties(String fromAddress, Integer maxAttempts, Dispatch dispatch) {

    public NotificationProperties {
        fromAddress = fromAddress == null || fromAddress.isBlank() ? "no-reply@bank.local" : fromAddress;
        maxAttempts = maxAttempts == null || maxAttempts < 1 ? 5 : Math.min(maxAttempts, 20);
        dispatch = dispatch == null ? new Dispatch(null, null, null, null, null, null) : dispatch;
    }

    /**
     * @param enabled        turns the scheduled worker on or off (tests drive it by hand)
     * @param pollIntervalMs pause between polls
     * @param batchSize      notifications taken per poll
     * @param lease          how long a worker owns a notification while delivering it
     * @param initialBackoff delay before the first retry; doubles each retry
     * @param maxBackoff     upper bound of the retry delay
     */
    public record Dispatch(Boolean enabled, Long pollIntervalMs, Integer batchSize, Duration lease,
                           Duration initialBackoff, Duration maxBackoff) {

        public Dispatch {
            enabled = enabled == null || enabled;
            pollIntervalMs = pollIntervalMs == null || pollIntervalMs < 100 ? 5000L : pollIntervalMs;
            batchSize = batchSize == null || batchSize < 1 ? 20 : Math.min(batchSize, 200);
            lease = lease == null ? Duration.ofMinutes(2) : lease;
            initialBackoff = initialBackoff == null ? Duration.ofSeconds(30) : initialBackoff;
            maxBackoff = maxBackoff == null ? Duration.ofHours(1) : maxBackoff;
        }
    }
}
