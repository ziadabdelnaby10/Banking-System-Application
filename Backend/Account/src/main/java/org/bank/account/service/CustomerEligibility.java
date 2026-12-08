package org.bank.account.service;

import org.bank.common.dto.enums.CustomerKycStatus;
import org.bank.common.dto.enums.CustomerStatus;
import org.bank.common.dto.response.CustomerEligibilityResponse;
import org.bank.common.exception.BusinessRuleException;

import java.util.UUID;

/** Decides whether a customer may be given a new account. */
public class CustomerEligibility {

    private final CustomerGateway customers;
    private final boolean requireKyc;

    public CustomerEligibility(CustomerGateway customers, boolean requireKyc) {
        this.customers = customers;
        this.requireKyc = requireKyc;
    }

    /** @throws BusinessRuleException when the customer is not ACTIVE, is in another branch, or lacks verified KYC */
    public void verify(UUID customerId, String branchCode) {
        CustomerEligibilityResponse customer = customers.find(customerId);
        if (customer.status() != CustomerStatus.ACTIVE) {
            throw new BusinessRuleException("Customer is " + customer.status() + " and cannot open an account");
        }
        if (!customer.branchCode().equalsIgnoreCase(branchCode)) {
            throw new BusinessRuleException("Customer belongs to branch " + customer.branchCode());
        }
        if (requireKyc && customer.kycStatus() != CustomerKycStatus.VERIFIED) {
            throw new BusinessRuleException("Customer KYC is " + customer.kycStatus() + "; it must be VERIFIED");
        }
    }
}
