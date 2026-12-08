package org.bank.account.service;

import org.bank.common.dto.enums.CustomerKycStatus;
import org.bank.common.dto.enums.CustomerStatus;
import org.bank.common.dto.response.CustomerEligibilityResponse;
import org.bank.common.exception.BusinessRuleException;
import org.bank.common.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CustomerEligibilityTest {

    private static final UUID ID = UUID.randomUUID();

    private static CustomerEligibility with(CustomerStatus status, CustomerKycStatus kyc, boolean requireKyc) {
        return new CustomerEligibility(id -> new CustomerEligibilityResponse(id, "C1", status, kyc, "BR001"), requireKyc);
    }

    @Test
    void anActiveVerifiedCustomerInTheSameBranchIsAccepted() {
        assertDoesNotThrow(() -> with(CustomerStatus.ACTIVE, CustomerKycStatus.VERIFIED, true).verify(ID, "br001"));
    }

    @Test
    void aBlockedCustomerIsRefused() {
        assertThrows(BusinessRuleException.class,
                () -> with(CustomerStatus.BLOCKED, CustomerKycStatus.VERIFIED, true).verify(ID, "BR001"));
    }

    @Test
    void aCustomerFromAnotherBranchIsRefused() {
        assertThrows(BusinessRuleException.class,
                () -> with(CustomerStatus.ACTIVE, CustomerKycStatus.VERIFIED, true).verify(ID, "BR002"));
    }

    @Test
    void pendingKycIsRefusedOnlyWhenRequired() {
        assertThrows(BusinessRuleException.class,
                () -> with(CustomerStatus.ACTIVE, CustomerKycStatus.PENDING, true).verify(ID, "BR001"));
        assertDoesNotThrow(() -> with(CustomerStatus.ACTIVE, CustomerKycStatus.PENDING, false).verify(ID, "BR001"));
    }

    @Test
    void anUnknownCustomerIsNotFound() {
        CustomerEligibility check = new CustomerEligibility(id -> {
            throw new ResourceNotFoundException("Customer", id);
        }, true);
        assertThrows(ResourceNotFoundException.class, () -> check.verify(ID, "BR001"));
    }
}
