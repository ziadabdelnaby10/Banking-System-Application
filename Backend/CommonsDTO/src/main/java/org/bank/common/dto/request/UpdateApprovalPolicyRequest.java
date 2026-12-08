package org.bank.common.dto.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Replaces the editable settings of an approval policy. A null {@code thresholdAmount} means "always needs approval". */
public record UpdateApprovalPolicyRequest(
        @Size(max = 255) String description,
        @PositiveOrZero @Digits(integer = 17, fraction = 2) BigDecimal thresholdAmount,
        @NotNull Boolean requiresChecker,
        @NotNull Boolean enabled) {
}
