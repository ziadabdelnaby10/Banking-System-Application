package org.bank.transaction.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Background recovery settings under {@code bank.transaction.recovery}.
 *
 * @param enabled    run the recovery jobs
 * @param stuckAfter a transaction APPROVED for longer than this is considered interrupted and is posted again
 * @param batchSize  most transactions recovered per run
 */
@ConfigurationProperties(prefix = "bank.transaction.recovery")
public record RecoveryProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("2m") Duration stuckAfter,
        @DefaultValue("20") int batchSize) {
}
