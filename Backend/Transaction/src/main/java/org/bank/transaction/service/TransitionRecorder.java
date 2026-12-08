package org.bank.transaction.service;

import lombok.RequiredArgsConstructor;
import org.bank.common.dto.enums.TransactionStatus;
import org.bank.transaction.event.TransactionEvents;
import org.bank.transaction.model.Transaction;
import org.bank.transaction.model.TransactionStatusHistory;
import org.bank.transaction.repository.TransactionStatusHistoryRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Writes the audit row and the outbox event for a status change, in the transaction that made the change. */
@Component
@RequiredArgsConstructor
public class TransitionRecorder {

    private final TransactionStatusHistoryRepository history;
    private final OutboxRecorder outbox;
    private final Clock clock;

    /** @param from previous status, or null for the first row of a transaction */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Transaction t, TransactionStatus from, String reason, UUID actor) {
        history.save(TransactionStatusHistory.of(t.getId(), from, t.getStatus(), reason, actor, OffsetDateTime.now(clock)));
        outbox.record(TransactionEvents.AGGREGATE, t.getId(), TransactionEvents.eventFor(t.getStatus()),
                new TransactionEvents.TransactionEvent(t.getId(), t.getTxnRef(), t.getType(), t.getStatus(), t.getAmount(),
                        t.getCurrency(), t.getFromAccountId(), t.getToAccountId(), actor, reason));
    }
}
