package org.bank.common.security.idempotency;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * Settings for the shared {@code Idempotency-Key} filter. Off by default: a service opts in with
 * {@code bank.idempotency.enabled=true} and adds the {@code idempotency_records} table to its schema.
 *
 * @param enabled         turns the filter on
 * @param ttl             how long a stored response can be replayed
 * @param inProgressTtl   after this a claim without a result is treated as crashed and can be taken over
 * @param maxBodyBytes    largest request body the filter will buffer (larger requests get 413)
 * @param excludePaths    Ant patterns never handled (responses that carry tokens must not be stored)
 * @param purgeInterval   how often expired records are deleted
 */
@ConfigurationProperties(prefix = "bank.idempotency")
public record IdempotencyProperties(
        boolean enabled,
        Duration ttl,
        Duration inProgressTtl,
        int maxBodyBytes,
        List<String> excludePaths,
        Duration purgeInterval) {

    public IdempotencyProperties {
        purgeInterval = purgeInterval == null ? Duration.ofHours(1) : purgeInterval;
        ttl = ttl == null ? Duration.ofHours(24) : ttl;
        inProgressTtl = inProgressTtl == null ? Duration.ofMinutes(2) : inProgressTtl;
        maxBodyBytes = maxBodyBytes <= 0 ? 256 * 1024 : maxBodyBytes;
        excludePaths = excludePaths == null ? List.of("/api/v1/auth/**", "/internal/**") : List.copyOf(excludePaths);
    }
}
