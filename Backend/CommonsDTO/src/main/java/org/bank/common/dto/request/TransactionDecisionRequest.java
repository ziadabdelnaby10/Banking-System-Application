package org.bank.common.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of approve / reject / reverse; the reason is mandatory and audited (ADR-005). */
public record TransactionDecisionRequest(
        @NotBlank @Size(max = 500) String reason) {
}
