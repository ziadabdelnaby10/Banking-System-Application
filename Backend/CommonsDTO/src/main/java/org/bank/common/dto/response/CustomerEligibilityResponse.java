package org.bank.common.dto.response;

import org.bank.common.dto.enums.CustomerKycStatus;
import org.bank.common.dto.enums.CustomerStatus;

import java.util.UUID;

/**
 * What another service needs to know before acting for a customer (service-to-service lookup). Deliberately small: no
 * personal data, only identity, standing and branch.
 */
public record CustomerEligibilityResponse(
        UUID id,
        String customerNo,
        CustomerStatus status,
        CustomerKycStatus kycStatus,
        String branchCode
) {
}
