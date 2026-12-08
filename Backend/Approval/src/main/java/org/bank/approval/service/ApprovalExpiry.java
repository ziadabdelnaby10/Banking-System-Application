package org.bank.approval.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bank.approval.config.ExpiryProperties;
import org.bank.approval.event.ApprovalEvents;
import org.bank.approval.model.ApprovalTask;
import org.bank.approval.repository.ApprovalTaskRepository;
import org.bank.common.dto.enums.ApprovalStatus;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * AP3: closes tasks nobody decided within {@code bank.approval.expiry.after}. Each expiry writes an
 * {@code approval.expired} outbox event in the same transaction, so Account and Transaction release what waited on it.
 * One task per transaction: a failure on one does not hold up the others.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "bank.approval.expiry", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ApprovalExpiry {

    /** Actor recorded on the event: expiry has no signed-in user. */
    public static final UUID SYSTEM_ACTOR = new UUID(0L, 0L);

    private final ApprovalTaskRepository tasks;
    private final OutboxRecorder outbox;
    private final ExpiryProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${bank.approval.expiry.interval:5m}",
            initialDelayString = "${bank.approval.expiry.initial-delay:60s}")
    public void scheduledRun() {
        expireOverdue();
    }

    /** @return how many tasks were expired */
    public int expireOverdue() {
        OffsetDateTime cutoff = OffsetDateTime.now(clock).minus(properties.after());
        List<UUID> overdue = tasks.findIdsByStatusAndCreatedAtBefore(ApprovalStatus.PENDING, cutoff,
                PageRequest.of(0, properties.batchSize()));
        int expired = 0;
        for (UUID id : overdue) {
            try {
                if (Boolean.TRUE.equals(tx.execute(status -> expire(id)))) {
                    expired++;
                }
            } catch (RuntimeException e) {
                // Decided concurrently (optimistic lock) or a transient failure: the next run re-checks.
                log.warn("Could not expire approval task {}: {}", id, e.getMessage());
            }
        }
        if (expired > 0) {
            log.info("Expired {} approval tasks older than {}", expired, describe(properties.after()));
        }
        return expired;
    }

    private boolean expire(UUID id) {
        ApprovalTask task = tasks.findById(id).orElse(null);
        if (task == null || task.getStatus() != ApprovalStatus.PENDING) {
            return false;
        }
        task.expire("Not decided within " + describe(properties.after()), OffsetDateTime.now(clock));
        outbox.record(ApprovalEvents.AGGREGATE, task.getId(), ApprovalEvents.EXPIRED,
                ApprovalEvents.payloadOf(task, SYSTEM_ACTOR));
        log.info("AUDIT approval-expired task={} entity={}:{}", task.getId(), task.getEntityType(), task.getEntityId());
        return true;
    }

    private static String describe(Duration duration) {
        return duration.toHours() >= 1 ? duration.toHours() + " hours" : duration.toMinutes() + " minutes";
    }
}
