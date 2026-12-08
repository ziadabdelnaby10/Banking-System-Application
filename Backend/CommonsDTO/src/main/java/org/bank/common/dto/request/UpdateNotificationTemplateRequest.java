package org.bank.common.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Replaces the editable parts of a template. {@code version} guards against lost updates (optimistic locking). */
public record UpdateNotificationTemplateRequest(
        @Size(max = 512) String subjectTemplate,
        @NotBlank @Size(max = 20000) String bodyTemplate,
        @Size(max = 1000) String description,
        Boolean sensitive,
        Long version) {
}
