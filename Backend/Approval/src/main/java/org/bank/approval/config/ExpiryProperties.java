package org.bank.approval.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Expiry of undecided tasks under {@code bank.approval.expiry}.
 *
 * @param enabled   run the expiry job
 * @param after     a PENDING task older than this is closed as EXPIRED
 * @param batchSize most tasks expired per run
 */
@ConfigurationProperties(prefix = "bank.approval.expiry")
public record ExpiryProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("72h") Duration after,
        @DefaultValue("100") int batchSize) {
}
