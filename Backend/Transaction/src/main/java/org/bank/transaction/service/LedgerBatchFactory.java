package org.bank.transaction.service;

import lombok.RequiredArgsConstructor;
import org.bank.common.dto.enums.EntryType;
import org.bank.common.dto.request.JournalEntryRequest;
import org.bank.common.dto.request.PostJournalBatchRequest;
import org.bank.transaction.config.TransactionProperties;
import org.bank.transaction.model.Transaction;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Turns a transaction into the balanced journal batch the Ledger expects. The debited side is {@code fromAccountId}
 * and the credited side {@code toAccountId}; a missing side is the bank's cash account. The transaction reference is
 * the batch reference, which makes posting idempotent: a retry can never post twice.
 */
@Component
@RequiredArgsConstructor
public class LedgerBatchFactory {

    static final String SOURCE_SERVICE = "transaction-service";

    private final TransactionProperties properties;

    public PostJournalBatchRequest forTransaction(Transaction t) {
        UUID cash = properties.cashAccountId();
        UUID debited = t.getFromAccountId() != null ? t.getFromAccountId() : cash;
        UUID credited = t.getToAccountId() != null ? t.getToAccountId() : cash;
        String reference = t.getDescription() != null ? t.getDescription() : t.getTxnRef();
        return new PostJournalBatchRequest(
                t.getTxnRef(),
                SOURCE_SERVICE,
                "transaction." + t.getType().name().toLowerCase(),
                List.of(new JournalEntryRequest(debited, EntryType.DEBIT, t.getAmount(), t.getCurrency(), reference),
                        new JournalEntryRequest(credited, EntryType.CREDIT, t.getAmount(), t.getCurrency(), reference)));
    }
}
