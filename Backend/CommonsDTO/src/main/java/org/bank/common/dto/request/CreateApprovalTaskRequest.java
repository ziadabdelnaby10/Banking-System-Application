package org.bank.common.dto.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Submits an operation of another service for a checker's decision. {@code amount} and {@code currency} are required
 * together and only when the policy has a threshold; the task is refused when the operation does not need approval.
 */
public record CreateApprovalTaskRequest(
        @NotBlank @Size(max = 80) @Pattern(regexp = "[A-Z0-9_]+", message = "must be an upper-case policy code") String policyCode,
        @NotNull ApprovalEntityType entityType,
        @NotNull UUID entityId,
        @NotNull ApprovalAction action,
        @NotBlank @Size(max = 20) String branchCode,
        @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount,
        @Pattern(regexp = "[A-Z]{3}", message = "must be an upper-case ISO-4217 code") String currency,
        @Size(max = 500) String summary) {
}
