package org.bank.common.dto.response;

import org.bank.common.dto.enums.NotificationChannel;
import org.bank.common.dto.enums.NotificationStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

/** List-row view of a notification (no body). The recipient is masked. */
public record NotificationSummaryResponse(
        UUID id,
        String templateCode,
        NotificationChannel channel,
        String recipient,
        String subject,
        NotificationStatus status,
        int attempts,
        OffsetDateTime createdAt,
        OffsetDateTime sentAt
) {
}
