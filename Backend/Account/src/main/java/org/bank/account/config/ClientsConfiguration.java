package org.bank.account.config;

import org.bank.account.client.ForwardCallerInterceptor;
import org.bank.account.client.RestApprovalGateway;
import org.bank.account.service.ApprovalGateway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/** Outbound HTTP to the Approval service; only present when {@code bank.account.approval.enabled=true}. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "bank.account.approval", name = "enabled", havingValue = "true")
public class ClientsConfiguration {

    @Bean
    @ConditionalOnMissingBean(ApprovalGateway.class)
    ApprovalGateway approvalGateway(
            @LoadBalanced RestClient.Builder loadBalanced,
            @Value("${bank.account.approval.base-url:http://approval-service}") String baseUrl,
            @Value("${bank.account.approval.connect-timeout:2s}") Duration connectTimeout,
            @Value("${bank.account.approval.read-timeout:5s}") Duration readTimeout) {
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        // The maker is the person who asked, so the caller's own token is forwarded (not a service token).
        return new RestApprovalGateway(loadBalanced.clone().baseUrl(baseUrl).requestFactory(factory)
                .requestInterceptor(new ForwardCallerInterceptor()).build());
    }
}
