package org.bank.notification.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.bank.common.dto.enums.NotificationChannel;
import org.bank.common.dto.enums.NotificationStatus;
import org.bank.common.exception.BusinessRuleException;
import org.bank.common.util.UuidV7Generator;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A message queued for delivery. State changes go through the methods below so the lifecycle
 * (PENDING -> SENT | FAILED | CANCELLED, FAILED -> PENDING on an operator retry) cannot be bypassed.
 * Holds no associations (no N+1); the template is referenced by its code only.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "notifications", indexes = {
        @Index(name = "notifications_due_idx", columnList = "next_attempt_at"),
        @Index(name = "notifications_created_idx", columnList = "created_at, id")
})
public class Notification {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "external_id", updatable = false, length = 128)
    private String externalId;

    @Column(name = "template_code", updatable = false, length = 120)
    private String templateCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, updatable = false, length = 20)
    private NotificationChannel channel;

    @Column(name = "recipient", nullable = false, updatable = false, length = 320)
    private String recipient;

    @Column(name = "subject", updatable = false, length = 512)
    private String subject;

    @Column(name = "body")
    private String body;

    @Column(name = "sensitive", nullable = false, updatable = false)
    private boolean sensitive;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private NotificationStatus status;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "max_attempts", nullable = false, updatable = false)
    private int maxAttempts;

    @Column(name = "next_attempt_at", nullable = false)
    private OffsetDateTime nextAttemptAt;

    @Column(name = "locked_until")
    private OffsetDateTime lockedUntil;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "correlation_id", nullable = false, updatable = false, length = 64)
    private String correlationId;

    @Column(name = "branch_code", updatable = false, length = 20)
    private String branchCode;

    @Column(name = "last_attempt_at")
    private OffsetDateTime lastAttemptAt;

    @Column(name = "sent_at")
    private OffsetDateTime sentAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public static Notification queue(String externalId, String templateCode, NotificationChannel channel,
                                     String recipient, String subject, String body, boolean sensitive,
                                     int maxAttempts, String correlationId, UUID createdBy, OffsetDateTime now) {
        return queue(externalId, templateCode, channel, recipient, subject, body, sensitive, maxAttempts, correlationId,
                createdBy, now, null);
    }

    public static Notification queue(String externalId, String templateCode, NotificationChannel channel,
                                     String recipient, String subject, String body, boolean sensitive,
                                     int maxAttempts, String correlationId, UUID createdBy, OffsetDateTime now,
                                     String branchCode) {
        Notification n = new Notification();
        n.branchCode = branchCode;
        n.externalId = externalId;
        n.templateCode = templateCode;
        n.channel = channel;
        n.recipient = recipient;
        n.subject = subject;
        n.body = body;
        n.sensitive = sensitive;
        n.status = NotificationStatus.PENDING;
        n.maxAttempts = maxAttempts;
        n.nextAttemptAt = now;
        n.correlationId = correlationId;
        n.createdBy = createdBy;
        n.updatedBy = createdBy;
        n.createdAt = now;
        n.updatedAt = now;
        return n;
    }

    // Assigned on persist so Spring Data sees a new entity and inserts without a prior SELECT.
    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = UuidV7Generator.generateUUIDV7();
        }
    }

    public boolean isPending() {
        return status == NotificationStatus.PENDING;
    }

    /** True when the worker may take it: pending, due, and not leased by another worker. */
    public boolean isDue(OffsetDateTime now) {
        return isPending() && !nextAttemptAt.isAfter(now) && (lockedUntil == null || lockedUntil.isBefore(now));
    }

    /** Reserves the notification for one worker until {@code leaseEnd}; if that worker dies the lease simply expires. */
    public void lease(OffsetDateTime leaseEnd, OffsetDateTime now) {
        this.lockedUntil = leaseEnd;
        this.updatedAt = now;
    }

    public void markSent(OffsetDateTime now) {
        requirePending();
        attempts++;
        status = NotificationStatus.SENT;
        lastAttemptAt = now;
        sentAt = now;
        lastError = null;
        lockedUntil = null;
        updatedAt = now;
        eraseBodyIfSensitive();
    }

    /**
     * Records a failed attempt. The notification becomes FAILED when the error is permanent or the attempts are used
     * up; otherwise it stays PENDING and is retried at {@code retryAt}.
     */
    public void markAttemptFailed(String error, boolean retryable, OffsetDateTime retryAt, OffsetDateTime now) {
        requirePending();
        attempts++;
        lastAttemptAt = now;
        lastError = error;
        lockedUntil = null;
        updatedAt = now;
        if (!retryable || attempts >= maxAttempts) {
            status = NotificationStatus.FAILED;
            eraseBodyIfSensitive();
        } else {
            nextAttemptAt = retryAt;
        }
    }

    /** Operator retry of a FAILED notification: gives it a fresh set of attempts. */
    public void retry(OffsetDateTime now, UUID by) {
        if (status != NotificationStatus.FAILED) {
            throw new BusinessRuleException("Only a FAILED notification can be retried (status is " + status + ")");
        }
        if (body == null) {
            throw new BusinessRuleException("The message content was erased after the failure; queue a new notification");
        }
        status = NotificationStatus.PENDING;
        attempts = 0;
        nextAttemptAt = now;
        lockedUntil = null;
        lastError = null;
        updatedAt = now;
        updatedBy = by;
    }

    public void cancel(OffsetDateTime now, UUID by) {
        if (status != NotificationStatus.PENDING) {
            throw new BusinessRuleException("Only a PENDING notification can be cancelled (status is " + status + ")");
        }
        status = NotificationStatus.CANCELLED;
        lockedUntil = null;
        updatedAt = now;
        updatedBy = by;
        eraseBodyIfSensitive();
    }

    private void requirePending() {
        if (!isPending()) {
            throw new BusinessRuleException("Notification is not pending (status is " + status + ")");
        }
    }

    private void eraseBodyIfSensitive() {
        if (sensitive) {
            body = null;
        }
    }
}
