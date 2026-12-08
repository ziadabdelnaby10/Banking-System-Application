package org.bank.transaction.service;

import org.bank.common.dto.request.PostJournalBatchRequest;
import org.bank.common.dto.response.JournalBatchResponse;
import org.bank.common.exception.GatewayUnavailableException;
import org.bank.common.exception.LedgerRejectedException;

/** Outbound port to the Ledger service. Posting is idempotent on {@code batchRef}. */
public interface LedgerGateway {

    /**
     * @throws LedgerRejectedException      the Ledger refused the batch (e.g. insufficient funds): retrying will not help
     * @throws GatewayUnavailableException  the Ledger could not be reached or failed: retrying may help
     */
    JournalBatchResponse post(PostJournalBatchRequest request);
}
