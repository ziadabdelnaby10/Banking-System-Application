package org.bank.common.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.bank.common.dto.enums.AuditActorType;

import java.util.Map;
import java.util.UUID;

/**
 * Appends one immutable record to the audit trail. {@code payload} carries the business facts of the event; values of
 * sensitive keys (password, token, national id, ...) are redacted by the Audit service before storage.
 * {@code correlationId} defaults to the id of the current request when omitted.
 */
public record RecordAuditEventRequest(
        UUID actorId,
        @NotNull AuditActorType actorType,
        @NotBlank @Size(max = 120) @Pattern(regexp = "[a-z0-9]+([._-][a-z0-9]+)*",
                message = "must be a dotted lower-case action name, e.g. account.status-changed") String action,
        @NotBlank @Size(max = 80) String entityType,
        @Size(max = 64) String entityId,
        @NotBlank @Size(max = 60) String sourceService,
        @Size(max = 50, message = "must not have more than 50 top-level keys") Map<String, Object> payload,
        @Pattern(regexp = "[0-9a-fA-F:.]{3,45}", message = "must be an IPv4 or IPv6 address") String ipAddress,
        @Size(max = 64) String correlationId) {
}
