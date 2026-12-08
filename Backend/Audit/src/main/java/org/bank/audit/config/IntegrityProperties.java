package org.bank.audit.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Integrity jobs under {@code bank.audit.integrity}.
 *
 * @param enabled            run the checkpoint and verification jobs
 * @param signingKey         HMAC key that signs checkpoints; keep it outside the database (secret store). Blank disables
 *                           checkpointing and the job logs why
 * @param checkpointInterval how often the chain head is checkpointed
 * @param verifyInterval     how often the whole chain and every checkpoint are verified
 */
@ConfigurationProperties(prefix = "bank.audit.integrity")
public record IntegrityProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("") String signingKey,
        @DefaultValue("1h") Duration checkpointInterval,
        @DefaultValue("6h") Duration verifyInterval) {
}
