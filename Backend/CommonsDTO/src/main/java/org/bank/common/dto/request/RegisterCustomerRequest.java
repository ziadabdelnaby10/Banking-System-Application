package org.bank.common.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record RegisterCustomerRequest(
        @NotBlank @Size(max = 200) String fullName,
        @Past LocalDate dateOfBirth,
        @NotBlank @Pattern(regexp = "[A-Za-z0-9 -]{5,30}", message = "must be 5-30 letters, digits, spaces or hyphens") String nationalId,
        @NotBlank @Size(max = 20) String branchCode,
        /** Required: email is the only channel the bank uses to notify customers. */
        @NotBlank @Email @Size(max = 254) String email,
        @Pattern(regexp = "\\+[1-9][0-9]{6,14}", message = "must be in international format, e.g. +201001234567") String phone
) {

    /** The national id and contact details are personal data: keep them out of logs. */
    @Override
    public String toString() {
        return "RegisterCustomerRequest[fullName=" + fullName + ", branchCode=" + branchCode + ", nationalId=***, email=***, phone=***]";
    }
}
