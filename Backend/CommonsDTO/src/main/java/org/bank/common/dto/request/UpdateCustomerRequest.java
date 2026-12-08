package org.bank.common.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.bank.common.dto.enums.RiskLevel;

import java.time.LocalDate;

/**
 * PATCH semantics: fields left null are unchanged. Changing the risk level additionally requires the
 * CUSTOMER_STATUS_CHANGE permission (compliance-level decision). The branch and national id cannot be changed here.
 * The email can be replaced but never cleared.
 */
public record UpdateCustomerRequest(
        @Size(min = 1, max = 200) String fullName,
        @Past LocalDate dateOfBirth,
        RiskLevel riskLevel,
        @Email @Size(min = 3, max = 254) String email,
        @Pattern(regexp = "\\+[1-9][0-9]{6,14}", message = "must be in international format, e.g. +201001234567") String phone
) {
    /** Keeps callers that do not touch contact details compiling. */
    public UpdateCustomerRequest(String fullName, LocalDate dateOfBirth, RiskLevel riskLevel) {
        this(fullName, dateOfBirth, riskLevel, null, null);
    }
}
