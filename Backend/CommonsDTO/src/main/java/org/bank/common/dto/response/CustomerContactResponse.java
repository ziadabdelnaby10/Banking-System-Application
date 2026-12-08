package org.bank.common.dto.response;

import org.bank.common.dto.enums.CustomerStatus;

import java.util.UUID;

/** Unmasked contact details for service-to-service use only (Notification). Never returned to staff or the Gateway. */
public record CustomerContactResponse(
        UUID id,
        String customerNo,
        String fullName,
        CustomerStatus status,
        String branchCode,
        /** Null for customers registered before email was required. */
        String email,
        String phone
) {

    /** Contact details are personal data: keep them out of logs. */
    @Override
    public String toString() {
        return "CustomerContactResponse[id=" + id + ", customerNo=" + customerNo + ", email=***, phone=***]";
    }
}
