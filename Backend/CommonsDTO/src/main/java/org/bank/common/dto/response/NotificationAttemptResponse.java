package org.bank.common.dto.response;

import org.bank.common.dto.enums.DeliveryAttemptStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

/** One delivery attempt of a notification through a provider. */
public record NotificationAttemptResponse(
        UUID id,
        UUID notificationId,
        String provider,
        DeliveryAttemptStatus status,
        String responseText,
        String correlationId,
        OffsetDateTime attemptAt
) {
}
