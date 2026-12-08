package org.bank.transaction.model;

import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.exception.BusinessRuleException;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static org.bank.common.dto.enums.TransactionStatus.APPROVED;
import static org.bank.common.dto.enums.TransactionStatus.DRAFT;
import static org.bank.common.dto.enums.TransactionStatus.FAILED;
import static org.bank.common.dto.enums.TransactionStatus.PENDING_APPROVAL;
import static org.bank.common.dto.enums.TransactionStatus.POSTED;
import static org.bank.common.dto.enums.TransactionStatus.REJECTED;

/** The only place that knows which status changes are legal. POSTED and REJECTED are terminal; FAILED can be retried. */
public final class TransactionStateMachine {

    private static final Map<TransactionStatus, Set<TransactionStatus>> ALLOWED = new EnumMap<>(TransactionStatus.class);

    static {
        ALLOWED.put(DRAFT, EnumSet.of(PENDING_APPROVAL, APPROVED));
        ALLOWED.put(PENDING_APPROVAL, EnumSet.of(APPROVED, REJECTED));
        ALLOWED.put(APPROVED, EnumSet.of(POSTED, FAILED));
        ALLOWED.put(FAILED, EnumSet.of(APPROVED));
        ALLOWED.put(POSTED, EnumSet.noneOf(TransactionStatus.class));
        ALLOWED.put(REJECTED, EnumSet.noneOf(TransactionStatus.class));
    }

    private TransactionStateMachine() {
    }

    public static boolean canTransition(TransactionStatus from, TransactionStatus to) {
        return ALLOWED.get(from).contains(to);
    }

    public static void require(TransactionStatus from, TransactionStatus to) {
        if (!canTransition(from, to)) {
            throw new BusinessRuleException("Transaction cannot move from " + from + " to " + to);
        }
    }
}
