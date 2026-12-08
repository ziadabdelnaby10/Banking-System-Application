package org.bank.notification.repository;

import jakarta.validation.constraints.Size;
import org.bank.common.dto.enums.NotificationChannel;
import org.bank.common.dto.enums.NotificationStatus;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.OffsetDateTime;

/** Optional filters of the notification search; {@code from} is inclusive and {@code to} exclusive (creation time). */
public record NotificationSearchCriteria(
        NotificationStatus status,
        NotificationChannel channel,
        @Size(max = 320) String recipient,
        @Size(max = 120) String templateCode,
        @Size(max = 64) String correlationId,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to) {
}
