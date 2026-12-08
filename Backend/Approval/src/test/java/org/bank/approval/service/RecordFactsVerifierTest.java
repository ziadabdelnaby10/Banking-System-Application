package org.bank.approval.service;

import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.request.CreateApprovalTaskRequest;
import org.bank.common.dto.response.RecordFactsResponse;
import org.bank.common.exception.BusinessRuleException;
import org.bank.common.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RecordFactsVerifierTest {

    private static final UUID ID = UUID.randomUUID();

    private static RecordFactsVerifier owning(String branch, String amount, String currency) {
        return new RecordFactsVerifier(new RecordFactsGateway() {
            @Override
            public boolean supports(ApprovalEntityType type) {
                return type == ApprovalEntityType.ACCOUNT || type == ApprovalEntityType.TRANSACTION;
            }

            @Override
            public RecordFactsResponse find(ApprovalEntityType type, UUID id) {
                return new RecordFactsResponse(id, branch, amount == null ? null : new BigDecimal(amount), currency);
            }
        });
    }

    private static CreateApprovalTaskRequest request(ApprovalEntityType type, String branch, String amount, String currency) {
        return new CreateApprovalTaskRequest("P", type, ID, ApprovalAction.POST_TRANSACTION, branch,
                amount == null ? null : new BigDecimal(amount), currency, null);
    }

    @Test
    void matchingFactsPass() {
        assertDoesNotThrow(() -> owning("BR001", "100.00", "EGP")
                .verify(request(ApprovalEntityType.TRANSACTION, "br001", "100", "EGP")));
    }

    @Test
    void aDifferentBranchIsRefused() {
        assertThrows(BusinessRuleException.class, () -> owning("BR001", null, null)
                .verify(request(ApprovalEntityType.ACCOUNT, "BR002", null, null)));
    }

    @Test
    void aDifferentAmountOrCurrencyIsRefused() {
        RecordFactsVerifier verifier = owning("BR001", "100.00", "EGP");
        assertThrows(BusinessRuleException.class,
                () -> verifier.verify(request(ApprovalEntityType.TRANSACTION, "BR001", "99.00", "EGP")));
        assertThrows(BusinessRuleException.class,
                () -> verifier.verify(request(ApprovalEntityType.TRANSACTION, "BR001", "100.00", "USD")));
    }

    @Test
    void anOmittedAmountIsNotCompared() {
        assertDoesNotThrow(() -> owning("BR001", "100.00", "EGP")
                .verify(request(ApprovalEntityType.TRANSACTION, "BR001", null, null)));
    }

    @Test
    void typesNobodyCanDescribeAreNotChecked() {
        assertDoesNotThrow(() -> owning("BR001", null, null)
                .verify(request(ApprovalEntityType.USER_ROLE, "BR999", null, null)));
    }

    @Test
    void anUnknownRecordIsNotFound() {
        RecordFactsVerifier verifier = new RecordFactsVerifier(new RecordFactsGateway() {
            @Override
            public boolean supports(ApprovalEntityType type) {
                return true;
            }

            @Override
            public RecordFactsResponse find(ApprovalEntityType type, UUID id) {
                throw new ResourceNotFoundException("Account", id);
            }
        });
        assertThrows(ResourceNotFoundException.class,
                () -> verifier.verify(request(ApprovalEntityType.ACCOUNT, "BR001", null, null)));
    }
}
