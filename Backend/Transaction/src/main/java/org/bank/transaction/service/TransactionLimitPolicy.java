package org.bank.transaction.service;

import lombok.RequiredArgsConstructor;
import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.dto.enums.TransactionType;
import org.bank.common.exception.BusinessRuleException;
import org.bank.transaction.config.TransactionProperties;
import org.bank.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Per-transaction and daily amount limits. The daily total counts what is already pending approval or approved as
 * well as posted, so a queue of pending requests cannot be used to exceed the limit. Reversals are exempt: they undo
 * a movement that already passed the limits.
 */
@Component
@RequiredArgsConstructor
public class TransactionLimitPolicy {

    private static final Set<TransactionStatus> COUNTED =
            EnumSet.of(TransactionStatus.PENDING_APPROVAL, TransactionStatus.APPROVED, TransactionStatus.POSTED);

    private final TransactionProperties properties;
    private final TransactionRepository repository;
    private final Clock clock;

    /** @param debitedAccount the customer account being debited, or null when money only comes in */
    public void check(TransactionType type, UUID debitedAccount, BigDecimal amount) {
        if (type == TransactionType.REVERSAL) {
            return;
        }
        BigDecimal perTransaction = properties.limits().perTransaction();
        if (amount.compareTo(perTransaction) > 0) {
            throw new BusinessRuleException("Amount exceeds the per-transaction limit of " + perTransaction.toPlainString());
        }
        if (debitedAccount == null) {
            return;
        }
        OffsetDateTime startOfDay = OffsetDateTime.now(clock).truncatedTo(ChronoUnit.DAYS);
        // Must run inside the caller's transaction: the lock is held until it commits, which closes the
        // check-then-insert race between concurrent debits of the same account.
        repository.lockAccountForLimits("txn-limit:" + debitedAccount);
        BigDecimal alreadyDebited = repository.sumDebited(debitedAccount, startOfDay, COUNTED, TransactionType.REVERSAL);
        BigDecimal daily = properties.limits().daily();
        if (alreadyDebited.add(amount).compareTo(daily) > 0) {
            throw new BusinessRuleException("Amount would exceed the daily limit of " + daily.toPlainString()
                    + " for this account");
        }
    }
}
