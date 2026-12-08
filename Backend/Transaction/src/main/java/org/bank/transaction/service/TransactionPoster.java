package org.bank.transaction.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.dto.request.PostJournalBatchRequest;
import org.bank.common.dto.response.JournalBatchResponse;
import org.bank.common.exception.BankException;
import org.bank.common.exception.ResourceNotFoundException;
import org.bank.common.security.principal.CurrentUser;
import org.bank.transaction.model.Transaction;
import org.bank.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Posts an APPROVED transaction to the Ledger and records the result. Deliberately not transactional itself: the
 * database is touched in two short transactions (read the request, write the outcome) and the remote call between them
 * holds no connection. If the process dies between the Ledger call and the outcome, the transaction stays APPROVED and
 * {@code retry} posts it again, which is safe because the Ledger deduplicates on the transaction reference.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TransactionPoster {

    private final TransactionRepository transactions;
    private final LedgerBatchFactory batches;
    private final LedgerGateway ledger;
    private final TransitionRecorder recorder;
    private final TransactionTemplate tx;
    private final Clock clock;

    /** @return the transaction as POSTED, or as FAILED with the reason when the Ledger did not take it */
    public Transaction post(UUID transactionId) {
        return post(transactionId, CurrentUser.require().userId());
    }

    /** Same, for callers with no signed-in user (the Approval event consumer): {@code actor} is the recorded actor. */
    public Transaction post(UUID transactionId, UUID actor) {
        PostJournalBatchRequest request = tx.execute(status -> {
            Transaction t = load(transactionId);
            if (t.getStatus() != TransactionStatus.APPROVED) {
                throw new org.bank.common.exception.BusinessRuleException("Only APPROVED transactions can be posted");
            }
            return batches.forTransaction(t);
        });

        UUID batchId = null;
        String failure = null;
        try {
            JournalBatchResponse batch = ledger.post(request);
            batchId = batch.id();
        } catch (BankException e) {
            failure = e.getMessage();
            log.warn("Posting of {} failed: {}", request.batchRef(), failure);
        }

        UUID resultBatchId = batchId;
        String resultFailure = failure;
        return tx.execute(status -> {
            Transaction t = load(transactionId);
            TransactionStatus from = t.getStatus();
            OffsetDateTime now = OffsetDateTime.now(clock);
            if (resultFailure == null) {
                t.markPosted(resultBatchId, now);
            } else {
                t.markFailed(resultFailure, now);
            }
            recorder.record(t, from, resultFailure, actor);
            return t;
        });
    }

    private Transaction load(UUID id) {
        return transactions.findById(id).orElseThrow(() -> new ResourceNotFoundException("Transaction", id));
    }
}
