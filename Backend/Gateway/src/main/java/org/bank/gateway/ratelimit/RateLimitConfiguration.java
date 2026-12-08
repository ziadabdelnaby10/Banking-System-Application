package org.bank.gateway.ratelimit;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

/**
 * Key resolvers for the Redis RequestRateLimiter. The key is the TCP peer address, which a client cannot
 * forge (X-Forwarded-For can be). Behind a trusted load balancer, enable forwarded-header processing so
 * the remote address reflects the real client.
 * <p>
 * Two resolvers with different prefixes keep the general and the strict (login) buckets separate in
 * Redis; otherwise both limiters would drain the same counter.
 */
@Configuration
public class RateLimitConfiguration {

    @Bean
    @Primary
    public KeyResolver clientIpKeyResolver() {
        return exchange -> Mono.just("ip:" + clientAddress(exchange));
    }

    @Bean
    public KeyResolver authClientIpKeyResolver() {
        return exchange -> Mono.just("auth:" + clientAddress(exchange));
    }

    private static String clientAddress(ServerWebExchange exchange) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        return remote == null || remote.getAddress() == null ? "unknown" : remote.getAddress().getHostAddress();
    }
}
