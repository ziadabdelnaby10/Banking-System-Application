package org.bank.common.dto.response;

import org.bank.common.dto.enums.NotificationChannel;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A notification template; use {@code version} when updating it. */
public record NotificationTemplateResponse(
        UUID id,
        String code,
        NotificationChannel channel,
        String subjectTemplate,
        String bodyTemplate,
        String description,
        boolean sensitive,
        long version,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
