package org.bank.transaction.config;

import org.bank.transaction.client.ForwardCallerInterceptor;
import org.bank.transaction.client.RestAccountGateway;
import org.bank.transaction.client.RestApprovalGateway;
import org.bank.transaction.client.RestLedgerGateway;
import org.bank.transaction.service.AccountGateway;
import org.bank.transaction.service.ApprovalGateway;
import org.bank.transaction.service.LedgerGateway;
import org.bank.common.security.client.ClientResilience;
import org.bank.common.security.client.ServiceTokenInterceptor;
import org.bank.common.security.client.ServiceTokenProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

/** Wires the outbound HTTP adapters (ports are {@link LedgerGateway} and {@link AccountGateway}). */
@Configuration(proxyBeanMethods = false)
public class ClientsConfiguration {

    /**
     * Default builder for anything that injects a plain {@code RestClient.Builder} (notably the Eureka client, which
     * would otherwise pick up the load-balanced one below and try to resolve the registry host as a service id).
     */
    @Bean
    @Primary
    RestClient.Builder plainRestClientBuilder() {
        return RestClient.builder();
    }

    /** Resolves service names such as {@code http://ledger-service} through Eureka. */
    @Bean
    @LoadBalanced
    RestClient.Builder loadBalancedRestClientBuilder() {
        return RestClient.builder();
    }

    @Bean
    LedgerGateway ledgerGateway(TransactionProperties properties, @LoadBalanced RestClient.Builder loadBalanced,
                                ServiceTokenProvider serviceTokens) {
        // Posting is done by this service, not by whoever happens to trigger it: a teller needs no LEDGER_POST.
        return new RestLedgerGateway(restClient(properties.clients().ledger(), loadBalanced, new ServiceTokenInterceptor(serviceTokens)),
                new ClientResilience("Ledger service", ClientResilience.Settings.defaults()));
    }

    @Bean
    AccountGateway accountGateway(TransactionProperties properties, @LoadBalanced RestClient.Builder loadBalanced) {
        // Account reads stay on the caller's token, so branch scoping and ACCOUNT_VIEW still apply.
        // Reads are safe to repeat, so one retry; the Ledger post keeps its own single retry (see RestLedgerGateway).
        return new RestAccountGateway(restClient(properties.clients().account(), loadBalanced, new ForwardCallerInterceptor()),
                new ClientResilience("Account service", ClientResilience.Settings.defaults().withMaxAttempts(2)));
    }

    /**
     * Submits high-value and reversal transactions for a checker. Present only when the approval flow is on. The caller's
     * own token is forwarded so the maker is the person who asked, not this service.
     */
    @Bean
    @ConditionalOnProperty(prefix = "bank.transaction.approval", name = "enabled", havingValue = "true")
    @ConditionalOnMissingBean(ApprovalGateway.class)
    ApprovalGateway approvalGateway(
            @LoadBalanced RestClient.Builder loadBalanced,
            @Value("${bank.transaction.approval.base-url:http://approval-service}") String baseUrl,
            @Value("${bank.transaction.approval.connect-timeout:2s}") Duration connectTimeout,
            @Value("${bank.transaction.approval.read-timeout:5s}") Duration readTimeout) {
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        return new RestApprovalGateway(loadBalanced.clone().baseUrl(baseUrl).requestFactory(factory)
                .requestInterceptor(new ForwardCallerInterceptor()).build());
    }

    /** Credentials this service presents to Identity for calls that have no user behind them. */
    @Bean
    ServiceTokenProvider serviceTokenProvider(
            @LoadBalanced RestClient.Builder loadBalanced,
            Clock clock,
            @Value("${bank.transaction.service-auth.identity-url:http://identity-service}") String identityUrl,
            @Value("${bank.transaction.service-auth.client-id:transaction-service}") String clientId,
            @Value("${bank.transaction.service-auth.client-secret}") String clientSecret) {
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        RestClient client = loadBalanced.clone().baseUrl(identityUrl).requestFactory(factory).build();
        return new ServiceTokenProvider(client, "/internal/v1/auth/token", clientId, clientSecret, clock);
    }

    private static RestClient restClient(TransactionProperties.Client client, RestClient.Builder loadBalanced,
                                         ClientHttpRequestInterceptor interceptor) {
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(client.connectTimeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(client.readTimeout());

        RestClient.Builder builder = client.loadBalanced() ? loadBalanced.clone() : RestClient.builder();
        return builder.baseUrl(client.baseUrl())
                .requestFactory(factory)
                .requestInterceptor(interceptor)
                .build();
    }
}
