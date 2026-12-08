package org.bank.notification.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.bank.common.dto.enums.DeliveryAttemptStatus;
import org.bank.common.util.UuidV7Generator;
import org.hibernate.annotations.Immutable;

import java.time.OffsetDateTime;
import java.util.UUID;

/** One try to deliver a notification through a provider. Append-only. */
@Getter
@Immutable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "notification_attempts")
public class NotificationAttempt {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "notification_id", nullable = false, updatable = false)
    private UUID notificationId;

    @Column(name = "provider", nullable = false, updatable = false, length = 120)
    private String provider;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, updatable = false, length = 20)
    private DeliveryAttemptStatus status;

    @Column(name = "response_text", updatable = false, length = 500)
    private String responseText;

    @Column(name = "correlation_id", nullable = false, updatable = false, length = 64)
    private String correlationId;

    @Column(name = "attempt_at", nullable = false, updatable = false)
    private OffsetDateTime attemptAt;

    public static NotificationAttempt of(UUID notificationId, String provider, DeliveryAttemptStatus status,
                                         String responseText, String correlationId, OffsetDateTime attemptAt) {
        NotificationAttempt a = new NotificationAttempt();
        a.notificationId = notificationId;
        a.provider = provider;
        a.status = status;
        a.responseText = responseText;
        a.correlationId = correlationId;
        a.attemptAt = attemptAt;
        return a;
    }

    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = UuidV7Generator.generateUUIDV7();
        }
    }
}
