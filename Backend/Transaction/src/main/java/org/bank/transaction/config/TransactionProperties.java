package org.bank.transaction.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

/**
 * Transaction settings under {@code bank.transaction}.
 *
 * @param cashAccountId the bank's cash account in the Ledger: the other side of every deposit and withdrawal
 *                      (must be listed in the Ledger's {@code bank.ledger.system-accounts})
 * @param limits        amount limits, applied in the account's currency
 * @param approval      when a transaction needs a second person (maker-checker, ADR-005)
 * @param clients       how to reach the Ledger and Account services
 */
@ConfigurationProperties(prefix = "bank.transaction")
public record TransactionProperties(
        @DefaultValue("00000000-0000-7000-8000-000000000001") UUID cashAccountId,
        @DefaultValue Limits limits,
        @DefaultValue Approval approval,
        @DefaultValue Clients clients) {

    /**
     * @param perTransaction largest single transaction (reversals are exempt)
     * @param daily          largest total debited from one account per UTC day, counting pending and posted transactions
     */
    public record Limits(@DefaultValue("1000000.00") BigDecimal perTransaction,
                         @DefaultValue("5000000.00") BigDecimal daily) {
    }

    /** @param threshold transactions of at least this amount, and every reversal, wait for a checker */
    public record Approval(@DefaultValue("50000.00") BigDecimal threshold) {
    }

    public record Clients(@DefaultValue Client ledger, @DefaultValue Client account) {

        public Clients {
            ledger = ledger.withBaseUrlIfMissing("http://ledger-service");
            account = account.withBaseUrlIfMissing("http://account-service");
        }
    }

    /**
     * @param baseUrl      service URL; a service name (resolved through Eureka) when {@code loadBalanced}
     * @param loadBalanced resolve {@code baseUrl} through the service registry
     */
    public record Client(String baseUrl,
                         @DefaultValue("true") boolean loadBalanced,
                         @DefaultValue("2s") Duration connectTimeout,
                         @DefaultValue("5s") Duration readTimeout) {

        Client withBaseUrlIfMissing(String fallback) {
            return new Client(baseUrl == null ? fallback : baseUrl, loadBalanced, connectTimeout, readTimeout);
        }
    }
}
