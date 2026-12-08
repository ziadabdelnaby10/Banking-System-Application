package org.bank.transaction.service;

import lombok.RequiredArgsConstructor;
import org.bank.common.exception.DuplicateResourceException;
import org.bank.transaction.model.IdempotencyKey;
import org.bank.transaction.repository.IdempotencyKeyRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Idempotency-Key handling. A key is scoped to the caller and remembered for {@value #TTL_DAYS} days together with a
 * fingerprint of the request: the same key and request returns the original transaction, the same key with a
 * different request is a conflict.
 */
@Component
@RequiredArgsConstructor
public class IdempotencyService {

    static final String RESOURCE_TRANSACTION = "TRANSACTION";
    static final long TTL_DAYS = 7;

    private final IdempotencyKeyRepository keys;
    private final Clock clock;

    /** @return the id of the transaction created by an earlier identical request, if any */
    @Transactional(readOnly = true)
    public Optional<UUID> findReplay(UUID caller, String key, String requestHash) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        return keys.findByCreatedByAndKeyValue(caller, key)
                .filter(existing -> existing.getExpiresAt().isAfter(now))
                .map(existing -> {
                    if (!existing.getRequestHash().equals(requestHash)) {
                        throw new DuplicateResourceException("Idempotency-Key was already used with a different request");
                    }
                    return existing.getResourceId();
                });
    }

    /** Stores the key in the caller's transaction; a concurrent use of the same key fails on the unique index. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void remember(UUID caller, String key, String requestHash, UUID transactionId, String correlationId) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        keys.findByCreatedByAndKeyValue(caller, key).filter(existing -> !existing.getExpiresAt().isAfter(now))
                .ifPresent(expired -> {
                    keys.delete(expired);
                    keys.flush();
                });
        keys.save(IdempotencyKey.create(caller, key, requestHash, RESOURCE_TRANSACTION, transactionId, correlationId, now,
                now.plus(Duration.ofDays(TTL_DAYS))));
    }
}
