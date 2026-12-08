package org.bank.notification.config;

import org.bank.notification.client.CustomerContactGateway;
import org.bank.notification.client.RestCustomerContactGateway;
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

/** Customer contact lookup for customer-facing event mail; only present when {@code bank.notification.contact-lookup.enabled=true}. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "bank.notification.contact-lookup", name = "enabled", havingValue = "true")
public class ContactClientConfiguration {

    @Bean
    @ConditionalOnMissingBean(ServiceTokenProvider.class)
    ServiceTokenProvider serviceTokenProvider(
            @LoadBalanced RestClient.Builder loadBalanced,
            Clock clock,
            @Value("${bank.notification.service-auth.identity-url:http://identity-service}") String identityUrl,
            @Value("${bank.notification.service-auth.client-id:notification-service}") String clientId,
            @Value("${bank.notification.service-auth.client-secret}") String clientSecret) {
        RestClient client = loadBalanced.clone().baseUrl(identityUrl)
                .requestFactory(factory(Duration.ofSeconds(2), Duration.ofSeconds(5))).build();
        return new ServiceTokenProvider(client, "/internal/v1/auth/token", clientId, clientSecret, clock);
    }

    @Bean
    @ConditionalOnMissingBean(CustomerContactGateway.class)
    CustomerContactGateway customerContactGateway(
            @LoadBalanced RestClient.Builder loadBalanced,
            ServiceTokenProvider serviceTokens,
            @Value("${bank.notification.contact-lookup.base-url:http://customer-service}") String baseUrl,
            @Value("${bank.notification.contact-lookup.connect-timeout:2s}") Duration connectTimeout,
            @Value("${bank.notification.contact-lookup.read-timeout:5s}") Duration readTimeout) {
        RestClient client = loadBalanced.clone().baseUrl(baseUrl).requestFactory(factory(connectTimeout, readTimeout))
                .requestInterceptor(new ServiceTokenInterceptor(serviceTokens)).build();
        return new RestCustomerContactGateway(client,
                new ClientResilience("Customer service", ClientResilience.Settings.defaults().withMaxAttempts(2)));
    }

    private static JdkClientHttpRequestFactory factory(Duration connectTimeout, Duration readTimeout) {
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}
