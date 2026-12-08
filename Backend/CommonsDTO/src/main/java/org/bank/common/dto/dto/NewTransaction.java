package org.bank.common.dto.dto;

import org.bank.common.dto.enums.TransactionType;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A validated request to create a transaction.
 *
 * @param fromAccountId debited account, null when the bank cash account is debited (deposit)
 * @param toAccountId   credited account, null when the bank cash account is credited (withdrawal)
 * @param branchCode    branch that owns the movement (used for branch scoping of reads)
 * @param reason        why, for reversals; recorded in the audit trail
 */
public record NewTransaction(TransactionType type, BigDecimal amount, String currency, UUID fromAccountId,
                             UUID toAccountId, String branchCode, String description, UUID reversalOf, String reason) {
}
