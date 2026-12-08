package org.bank.account.config;

import org.bank.account.client.RestCustomerGateway;
import org.bank.account.service.CustomerEligibility;
import org.bank.account.service.CustomerGateway;
import org.bank.common.security.client.ClientResilience;
import org.bank.common.security.client.ServiceTokenInterceptor;
import org.bank.common.security.client.ServiceTokenProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

/** Customer eligibility check on account opening; only present when {@code bank.account.customer-check.enabled=true}. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "bank.account.customer-check", name = "enabled", havingValue = "true")
public class CustomerClientConfiguration {

    @Bean
    @ConditionalOnMissingBean(ServiceTokenProvider.class)
    ServiceTokenProvider serviceTokenProvider(
            @LoadBalanced RestClient.Builder loadBalanced,
            Clock clock,
            @Value("${bank.account.service-auth.identity-url:http://identity-service}") String identityUrl,
            @Value("${bank.account.service-auth.client-id:account-service}") String clientId,
            @Value("${bank.account.service-auth.client-secret}") String clientSecret) {
        RestClient client = loadBalanced.clone().baseUrl(identityUrl).requestFactory(factory(Duration.ofSeconds(2), Duration.ofSeconds(5))).build();
        return new ServiceTokenProvider(client, "/internal/v1/auth/token", clientId, clientSecret, clock);
    }

    @Bean
    @ConditionalOnMissingBean(CustomerGateway.class)
    CustomerGateway customerGateway(
            @LoadBalanced RestClient.Builder loadBalanced,
            ServiceTokenProvider serviceTokens,
            @Value("${bank.account.customer-check.base-url:http://customer-service}") String baseUrl,
            @Value("${bank.account.customer-check.connect-timeout:2s}") Duration connectTimeout,
            @Value("${bank.account.customer-check.read-timeout:5s}") Duration readTimeout) {
        RestClient client = loadBalanced.clone().baseUrl(baseUrl).requestFactory(factory(connectTimeout, readTimeout))
                .requestInterceptor(new ServiceTokenInterceptor(serviceTokens)).build();
        return new RestCustomerGateway(client,
                new ClientResilience("Customer service", ClientResilience.Settings.defaults().withMaxAttempts(2)));
    }

    @Bean
    CustomerEligibility customerEligibility(CustomerGateway customers,
            @Value("${bank.account.customer-check.require-kyc:true}") boolean requireKyc) {
        return new CustomerEligibility(customers, requireKyc);
    }

    private static JdkClientHttpRequestFactory factory(Duration connectTimeout, Duration readTimeout) {
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}
