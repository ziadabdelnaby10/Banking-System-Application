package org.bank.transaction.service;

import lombok.RequiredArgsConstructor;
import org.bank.common.exception.ResourceNotFoundException;
import org.bank.common.security.access.BranchAccessEvaluator;
import org.bank.transaction.model.Transaction;
import org.bank.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Loads a transaction only if the caller may see its branch. Outside the caller's branch it is reported as not found
 * (404, not 403), so ids of other branches cannot be probed.
 */
@Component
@RequiredArgsConstructor
public class TransactionAccess {

    private final TransactionRepository transactions;
    private final BranchAccessEvaluator branchAccess;

    public Transaction require(UUID id) {
        Transaction transaction = transactions.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction", id));
        if (!branchAccess.canAccess(transaction.getBranchCode())) {
            throw new ResourceNotFoundException("Transaction", id);
        }
        return transaction;
    }
}
