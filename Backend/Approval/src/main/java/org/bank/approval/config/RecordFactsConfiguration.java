package org.bank.approval.config;

import org.bank.approval.client.RestRecordFactsGateway;
import org.bank.approval.service.RecordFactsGateway;
import org.bank.approval.service.RecordFactsVerifier;
import org.bank.common.dto.enums.ApprovalEntityType;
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
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;

/** AP6 verification of submitted facts; only present when {@code bank.approval.verify-facts.enabled=true}. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "bank.approval.verify-facts", name = "enabled", havingValue = "true")
public class RecordFactsConfiguration {

    /**
     * Default builder for anything that injects a plain {@code RestClient.Builder} (notably the Eureka client, which
     * would otherwise pick up the load-balanced one below and try to resolve the registry host as a service id).
     */
    @Bean
    @Primary
    RestClient.Builder plainRestClientBuilder() {
        return RestClient.builder();
    }

    @Bean
    @LoadBalanced
    RestClient.Builder loadBalancedRestClientBuilder() {
        return RestClient.builder();
    }

    @Bean
    ServiceTokenProvider serviceTokenProvider(
            @LoadBalanced RestClient.Builder loadBalanced,
            Clock clock,
            @Value("${bank.approval.service-auth.identity-url:http://identity-service}") String identityUrl,
            @Value("${bank.approval.service-auth.client-id:approval-service}") String clientId,
            @Value("${bank.approval.service-auth.client-secret}") String clientSecret) {
        RestClient client = loadBalanced.clone().baseUrl(identityUrl)
                .requestFactory(factory(Duration.ofSeconds(2), Duration.ofSeconds(5))).build();
        return new ServiceTokenProvider(client, "/internal/v1/auth/token", clientId, clientSecret, clock);
    }

    @Bean
    @ConditionalOnMissingBean(RecordFactsGateway.class)
    RecordFactsGateway recordFactsGateway(
            @LoadBalanced RestClient.Builder loadBalanced,
            ServiceTokenProvider serviceTokens,
            @Value("${bank.approval.verify-facts.account-url:http://account-service}") String accountUrl,
            @Value("${bank.approval.verify-facts.transaction-url:http://transaction-service}") String transactionUrl,
            @Value("${bank.approval.verify-facts.connect-timeout:2s}") Duration connectTimeout,
            @Value("${bank.approval.verify-facts.read-timeout:5s}") Duration readTimeout) {
        var factory = factory(connectTimeout, readTimeout);
        var interceptor = new ServiceTokenInterceptor(serviceTokens);
        return new RestRecordFactsGateway(Map.of(
                ApprovalEntityType.ACCOUNT,
                loadBalanced.clone().baseUrl(accountUrl).requestFactory(factory).requestInterceptor(interceptor).build(),
                ApprovalEntityType.TRANSACTION,
                loadBalanced.clone().baseUrl(transactionUrl).requestFactory(factory).requestInterceptor(interceptor).build()),
                new ClientResilience("Record owner service", ClientResilience.Settings.defaults().withMaxAttempts(2)));
    }

    @Bean
    RecordFactsVerifier recordFactsVerifier(RecordFactsGateway facts) {
        return new RecordFactsVerifier(facts);
    }

    private static JdkClientHttpRequestFactory factory(Duration connectTimeout, Duration readTimeout) {
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}
