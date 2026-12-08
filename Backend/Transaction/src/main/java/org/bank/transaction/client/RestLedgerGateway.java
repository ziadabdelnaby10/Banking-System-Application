package org.bank.transaction.client;

import org.bank.common.dto.request.PostJournalBatchRequest;
import org.bank.common.dto.response.JournalBatchResponse;
import org.bank.common.error.ApiErrorDetail;
import org.bank.common.exception.GatewayUnavailableException;
import org.bank.transaction.service.LedgerGateway;
import org.bank.common.exception.LedgerRejectedException;
import org.bank.common.security.client.ClientResilience;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Posts journal batches to {@code POST /api/v1/ledger/journal-batches}.
 *
 * <p>Transport failures (timeouts, connection resets) are retried once: the Ledger deduplicates on {@code batchRef},
 * so a repeated post returns the existing batch instead of posting twice. The first call after a Ledger restart is the
 * usual cause.
 */
public class RestLedgerGateway implements LedgerGateway {

    private static final Logger log = LoggerFactory.getLogger(RestLedgerGateway.class);
    private static final String BATCHES = "/api/v1/ledger/journal-batches";
    private static final int MAX_ATTEMPTS = 2;

    private final RestClient client;
    private final ClientResilience resilience;

    public RestLedgerGateway(RestClient client) {
        this(client, null);
    }

    /** @param resilience circuit breaker around the whole post (it already retries internally); null for none */
    public RestLedgerGateway(RestClient client, ClientResilience resilience) {
        this.client = client;
        this.resilience = resilience;
    }

    @Override
    public JournalBatchResponse post(PostJournalBatchRequest request) {
        return resilience == null ? postWithRetry(request) : resilience.call(() -> postWithRetry(request));
    }

    private JournalBatchResponse postWithRetry(PostJournalBatchRequest request) {
        for (int attempt = 1; ; attempt++) {
            try {
                return postOnce(request);
            } catch (ResourceAccessException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    log.error("Ledger call failed for batch {} after {} attempts", request.batchRef(), attempt, e);
                    throw new GatewayUnavailableException("Ledger service");
                }
                log.warn("Ledger call failed for batch {} (attempt {}), retrying: {}", request.batchRef(), attempt, e.getMessage());
            }
        }
    }

    private JournalBatchResponse postOnce(PostJournalBatchRequest request) {
        try {
            JournalBatchResponse batch = client.post().uri(BATCHES).body(request).retrieve().body(JournalBatchResponse.class);
            if (batch == null) {
                throw new GatewayUnavailableException("Ledger service");
            }
            return batch;
        } catch (HttpClientErrorException e) {
            log.warn("Ledger rejected batch {}: {} {}", request.batchRef(), e.getStatusCode(), e.getMessage());
            throw new LedgerRejectedException(rejectionMessage(e));
        } catch (RestClientException e) {
            if (e instanceof ResourceAccessException) {
                throw e;
            }
            log.error("Ledger call failed for batch {}", request.batchRef(), e);
            throw new GatewayUnavailableException("Ledger service");
        }
    }

    private static String rejectionMessage(HttpClientErrorException e) {
        int status = e.getStatusCode().value();
        if (status == 401 || status == 403) {
            return "The Ledger refused the posting: caller is not permitted to post";
        }
        try {
            ApiErrorDetail detail = e.getResponseBodyAs(ApiErrorDetail.class);
            if (detail != null && detail.message() != null) {
                return "The Ledger refused the posting: " + detail.message();
            }
        } catch (RuntimeException ignored) {
            // fall through to the generic message
        }
        return "The Ledger refused the posting";
    }
}
