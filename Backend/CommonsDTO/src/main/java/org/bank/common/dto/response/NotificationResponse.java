package org.bank.common.dto.response;

import org.bank.common.dto.enums.NotificationChannel;
import org.bank.common.dto.enums.NotificationStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A notification and its delivery state. The recipient is masked; {@code body} is null for sensitive templates
 * (e.g. one-time codes) and once such a notification has been delivered.
 */
public record NotificationResponse(
        UUID id,
        String externalId,
        String templateCode,
        NotificationChannel channel,
        String recipient,
        String subject,
        String body,
        NotificationStatus status,
        int attempts,
        int maxAttempts,
        OffsetDateTime nextAttemptAt,
        String lastError,
        String correlationId,
        OffsetDateTime createdAt,
        OffsetDateTime lastAttemptAt,
        OffsetDateTime sentAt,
        UUID createdBy
) {
}
