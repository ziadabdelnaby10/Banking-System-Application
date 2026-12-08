package org.bank.notification.delivery;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bank.common.dto.enums.DeliveryAttemptStatus;
import org.bank.common.dto.enums.NotificationChannel;
import org.bank.common.dto.enums.NotificationStatus;
import org.bank.common.security.correlation.CorrelationIds;
import org.bank.notification.config.NotificationProperties;
import org.bank.notification.event.NotificationEvents;
import org.bank.notification.model.Notification;
import org.bank.notification.model.NotificationAttempt;
import org.bank.notification.repository.NotificationAttemptRepository;
import org.bank.notification.repository.NotificationRepository;
import org.bank.notification.service.OutboxRecorder;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Delivers due notifications in three steps so that no database transaction or row lock is held while a provider
 * is slow: (1) a short transaction leases a batch with {@code FOR UPDATE SKIP LOCKED}, (2) each message is sent
 * without a transaction, (3) a short transaction per message records the attempt and the new state. A worker that
 * dies after step 1 loses its lease and the message is picked up again (at-least-once, as ADR-007 states).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeliveryProcessor {

    private static final int MAX_ERROR_LENGTH = 500;

    private final NotificationRepository notifications;
    private final NotificationAttemptRepository attempts;
    private final ChannelSenders senders;
    private final RetryPolicy retryPolicy;
    private final OutboxRecorder outbox;
    private final NotificationProperties properties;
    private final TransactionTemplate transactions;
    private final Clock clock;

    /** Processes one batch and returns how many notifications were attempted. */
    public int processDueBatch() {
        List<Job> jobs = transactions.execute(status -> leaseBatch());
        if (jobs == null || jobs.isEmpty()) {
            return 0;
        }
        jobs.forEach(this::deliver);
        return jobs.size();
    }

    private List<Job> leaseBatch() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        List<UUID> ids = notifications.lockDueIds(now, properties.dispatch().batchSize());
        if (ids.isEmpty()) {
            return List.of();
        }
        OffsetDateTime leaseEnd = now.plus(properties.dispatch().lease());
        return notifications.findAllById(ids).stream()
                .filter(n -> n.isDue(now))
                .peek(n -> n.lease(leaseEnd, now))
                .map(Job::of)
                .toList();
    }

    private void deliver(Job job) {
        MDC.put(CorrelationIds.MDC_KEY, job.correlationId());
        try {
            Outcome outcome = send(job);
            transactions.executeWithoutResult(status -> record(job, outcome));
        } catch (RuntimeException ex) {
            // Recording failed (e.g. database down): the lease expires and the message is tried again.
            log.error("Could not record the delivery result of notification {}", job.id(), ex);
        } finally {
            MDC.remove(CorrelationIds.MDC_KEY);
        }
    }

    private Outcome send(Job job) {
        NotificationChannelSender sender = senders.find(job.channel()).orElse(null);
        if (sender == null) {
            return Outcome.failure("none", "No sender for channel " + job.channel(), false);
        }
        try {
            sender.send(new OutboundMessage(job.id(), job.channel(), job.recipient(), job.subject(), job.body()));
            return Outcome.success(sender.provider());
        } catch (DeliveryException ex) {
            log.warn("Delivery of notification {} failed (retryable={}): {}", job.id(), ex.isRetryable(), ex.getMessage());
            return Outcome.failure(sender.provider(), ex.getMessage(), ex.isRetryable());
        } catch (RuntimeException ex) {
            log.error("Unexpected error delivering notification {}", job.id(), ex);
            return Outcome.failure(sender.provider(), "Unexpected error: " + ex.getClass().getSimpleName(), true);
        }
    }

    private void record(Job job, Outcome outcome) {
        Notification notification = notifications.findById(job.id()).orElse(null);
        if (notification == null) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        attempts.save(NotificationAttempt.of(job.id(), outcome.provider(),
                outcome.success() ? DeliveryAttemptStatus.SUCCESS : DeliveryAttemptStatus.FAILURE,
                outcome.message(), job.correlationId(), now));
        if (!notification.isPending()) {
            return; // cancelled while it was being sent: keep the attempt, leave the state alone
        }
        if (outcome.success()) {
            notification.markSent(now);
            publish(notification, NotificationEvents.SENT);
            return;
        }
        OffsetDateTime retryAt = now.plus(retryPolicy.delayAfter(notification.getAttempts() + 1));
        notification.markAttemptFailed(outcome.message(), outcome.retryable(), retryAt, now);
        if (notification.getStatus() == NotificationStatus.FAILED) {
            publish(notification, NotificationEvents.FAILED);
        }
    }

    private void publish(Notification n, String eventType) {
        outbox.record(NotificationEvents.AGGREGATE, n.getId(), eventType,
                new NotificationEvents.Delivery(n.getId(), n.getChannel().name(), n.getTemplateCode(), n.getAttempts()),
                n.getCorrelationId());
    }

    private record Job(UUID id, NotificationChannel channel, String recipient, String subject, String body,
                       String correlationId) {
        static Job of(Notification n) {
            return new Job(n.getId(), n.getChannel(), n.getRecipient(), n.getSubject(), n.getBody(), n.getCorrelationId());
        }
    }

    private record Outcome(boolean success, String provider, String message, boolean retryable) {
        static Outcome success(String provider) {
            return new Outcome(true, provider, "OK", false);
        }

        static Outcome failure(String provider, String message, boolean retryable) {
            String text = message == null ? "Delivery failed" : message;
            return new Outcome(false, provider,
                    text.length() > MAX_ERROR_LENGTH ? text.substring(0, MAX_ERROR_LENGTH) : text, retryable);
        }
    }
}
