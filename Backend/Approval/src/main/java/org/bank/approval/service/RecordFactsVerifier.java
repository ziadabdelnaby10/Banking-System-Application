package org.bank.approval.service;

import org.bank.common.dto.request.CreateApprovalTaskRequest;
import org.bank.common.dto.response.RecordFactsResponse;
import org.bank.common.exception.BusinessRuleException;

/**
 * AP6: the caller's branch, amount and currency are claims. Before a task is opened they are compared with what the
 * owning service holds, so a checker never decides on facts the maker invented.
 */
public class RecordFactsVerifier {

    private final RecordFactsGateway facts;

    public RecordFactsVerifier(RecordFactsGateway facts) {
        this.facts = facts;
    }

    /** @throws BusinessRuleException on any mismatch; {@code ResourceNotFoundException} when the record is unknown */
    public void verify(CreateApprovalTaskRequest request) {
        if (!facts.supports(request.entityType())) {
            return;
        }
        RecordFactsResponse record = facts.find(request.entityType(), request.entityId());
        if (!record.branchCode().equalsIgnoreCase(request.branchCode())) {
            throw new BusinessRuleException("The " + request.entityType() + " does not belong to branch " + request.branchCode());
        }
        if (request.amount() != null && record.amount() != null && request.amount().compareTo(record.amount()) != 0) {
            throw new BusinessRuleException("The submitted amount does not match the " + request.entityType());
        }
        if (request.currency() != null && record.currency() != null && !request.currency().equals(record.currency())) {
            throw new BusinessRuleException("The submitted currency does not match the " + request.entityType());
        }
    }
}
