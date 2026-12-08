package org.bank.transaction.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bank.common.dto.enums.TransactionStatus;
import org.bank.transaction.config.RecoveryProperties;
import org.bank.transaction.repository.IdempotencyKeyRepository;
import org.bank.transaction.repository.TransactionRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Housekeeping that makes the posting flow self-healing.
 * <ul>
 *   <li>A transaction left APPROVED (the process died between the Ledger call and the outcome, or the Ledger was
 *       down) is posted again. Safe: the Ledger deduplicates on the transaction reference.</li>
 *   <li>Expired idempotency keys are deleted.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "bank.transaction.recovery", name = "enabled", havingValue = "true", matchIfMissing = true)
public class StuckTransactionRecovery {

    /** Actor recorded in the history for automatic recovery (no signed-in user). */
    public static final UUID SYSTEM_ACTOR = new UUID(0L, 0L);

    private final TransactionRepository transactions;
    private final IdempotencyKeyRepository idempotencyKeys;
    private final TransactionPoster poster;
    private final RecoveryProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${bank.transaction.recovery.interval:30s}",
            initialDelayString = "${bank.transaction.recovery.initial-delay:60s}")
    public void repostStuckTransactions() {
        recoverStuck();
    }

    @Scheduled(fixedDelayString = "${bank.transaction.recovery.purge-interval:1h}",
            initialDelayString = "${bank.transaction.recovery.initial-delay:60s}")
    public void purgeExpiredIdempotencyKeys() {
        purgeExpiredKeys();
    }

    /** @return how many transactions were posted again */
    public int recoverStuck() {
        OffsetDateTime cutoff = OffsetDateTime.now(clock).minus(properties.stuckAfter());
        List<UUID> stuck = transactions.findIdsByStatusAndUpdatedAtBefore(TransactionStatus.APPROVED, cutoff,
                PageRequest.of(0, properties.batchSize()));
        int recovered = 0;
        for (UUID id : stuck) {
            try {
                var result = poster.post(id, SYSTEM_ACTOR);
                log.info("Recovered stuck transaction {}: now {}", result.getTxnRef(), result.getStatus());
                recovered++;
            } catch (RuntimeException e) {
                // Another instance may have finished it first, or the state changed; the next run re-checks.
                log.warn("Could not recover transaction {}: {}", id, e.getMessage());
            }
        }
        return recovered;
    }

    /** @return how many expired keys were deleted */
    public int purgeExpiredKeys() {
        Integer deleted = tx.execute(status -> idempotencyKeys.deleteExpired(OffsetDateTime.now(clock)));
        int count = deleted == null ? 0 : deleted;
        if (count > 0) {
            log.info("Deleted {} expired idempotency keys", count);
        }
        return count;
    }
}
