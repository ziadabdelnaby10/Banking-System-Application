package org.bank.common.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.bank.common.dto.enums.NotificationChannel;

/**
 * Creates a notification template ({@code sensitive} defaults to false). Placeholders use the form {@code {{name}}}. A {@code sensitive} template (e.g. one
 * carrying a one-time code) is not shown by the API when queued and its rendered body is erased once delivered.
 */
public record CreateNotificationTemplateRequest(
        @NotBlank @Size(max = 120) @Pattern(regexp = "[A-Z0-9]+(_[A-Z0-9]+)*",
                message = "must be an upper-case code, e.g. MFA_CODE") String code,
        NotificationChannel channel,
        @Size(max = 512) String subjectTemplate,
        @NotBlank @Size(max = 20000) String bodyTemplate,
        @Size(max = 1000) String description,
        Boolean sensitive) {
}
