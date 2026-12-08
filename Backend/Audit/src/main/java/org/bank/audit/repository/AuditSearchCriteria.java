package org.bank.audit.repository;

import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Optional filters of the audit search; {@code from} is inclusive and {@code to} exclusive (on the creation time). */
public record AuditSearchCriteria(
        @Size(max = 80) String entityType,
        @Size(max = 64) String entityId,
        UUID actorId,
        @Size(max = 120) String action,
        @Size(max = 60) String sourceService,
        @Size(max = 64) String correlationId,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to) {
}
