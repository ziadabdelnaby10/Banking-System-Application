package org.bank.common.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of approve / reject / cancel; the reason is mandatory and becomes part of the audit trail (ADR-005). */
public record DecideApprovalRequest(
        @NotBlank @Size(min = 5, max = 500) String reason) {
}
