package org.bank.transaction.service;

import lombok.RequiredArgsConstructor;
import org.bank.common.dto.enums.TransactionType;
import org.bank.transaction.config.TransactionProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/** Decides when a transaction needs a checker (maker-checker, ADR-005). */
@Component
@RequiredArgsConstructor
public class ApprovalPolicy {

    private final TransactionProperties properties;

    /** Every reversal, and every transaction of at least the configured threshold, waits for a second person. */
    public boolean requiresApproval(TransactionType type, BigDecimal amount) {
        return type == TransactionType.REVERSAL || amount.compareTo(properties.approval().threshold()) >= 0;
    }
}
