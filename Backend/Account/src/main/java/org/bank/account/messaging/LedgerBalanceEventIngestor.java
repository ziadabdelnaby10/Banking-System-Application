package org.bank.account.messaging;

import lombok.extern.slf4j.Slf4j;
import org.bank.account.service.AccountService;
import org.bank.common.dto.request.ApplyBalanceSnapshotRequest;
import org.bank.common.messaging.EventEnvelope;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Mirrors Ledger balances into Account. No de-duplication table is needed: the snapshot carries Ledger's monotonic
 * {@code balanceVersion} and {@link AccountService#applyBalanceSnapshot} ignores anything not newer than the stored
 * version, so duplicate and out-of-order deliveries are harmless.
 */
@Slf4j
@Service
public class LedgerBalanceEventIngestor {

    static final String BALANCE_UPDATED = "ledger.balance-updated";

    private final AccountService accounts;
    private final JsonMapper jsonMapper;

    public LedgerBalanceEventIngestor(AccountService accounts, JsonMapper jsonMapper) {
        this.accounts = accounts;
        this.jsonMapper = jsonMapper;
    }

    /** @return true when a balance snapshot was handed to Account; false for other Ledger events */
    public boolean ingest(String message) {
        EventEnvelope event = jsonMapper.readValue(message, EventEnvelope.class);
        if (!BALANCE_UPDATED.equals(event.eventType())) {
            return false;
        }
        accounts.applyBalanceSnapshot(jsonMapper.treeToValue(event.payload(), ApplyBalanceSnapshotRequest.class));
        return true;
    }
}
