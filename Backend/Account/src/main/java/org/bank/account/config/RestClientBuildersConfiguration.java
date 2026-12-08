package org.bank.account.config;

import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.web.client.RestClient;

/** Builders shared by every outbound client (Approval, Customer, Identity token endpoint). */
@Configuration(proxyBeanMethods = false)
public class RestClientBuildersConfiguration {

    /**
     * Default builder for anything that injects a plain {@code RestClient.Builder} (notably the Eureka client, which
     * would otherwise pick up the load-balanced one below and try to resolve the registry host as a service id).
     */
    @Bean
    @Primary
    RestClient.Builder plainRestClientBuilder() {
        return RestClient.builder();
    }

    /** Resolves service names such as {@code http://approval-service} through Eureka. */
    @Bean
    @LoadBalanced
    RestClient.Builder loadBalancedRestClientBuilder() {
        return RestClient.builder();
    }
}
