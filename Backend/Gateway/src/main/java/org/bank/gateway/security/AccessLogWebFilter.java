package org.bank.gateway.security;

import org.bank.common.security.correlation.CorrelationIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Logs one line per request with the correlation id assigned by the shared {@code CorrelationIdWebFilter}, so the
 * edge shows the same id as the downstream services. Runs inside that filter.
 */
@Component
public class AccessLogWebFilter implements WebFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(AccessLogWebFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return chain.filter(exchange).doFinally(signal -> {
            String id = exchange.getRequest().getHeaders().getFirst(CorrelationIds.HEADER);
            if (id != null) {
                MDC.put(CorrelationIds.MDC_KEY, id);
            }
            try {
                log.info("{} {} -> {}", exchange.getRequest().getMethod(), exchange.getRequest().getPath().value(),
                        exchange.getResponse().getStatusCode());
            } finally {
                MDC.remove(CorrelationIds.MDC_KEY);
            }
        });
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 20;
    }
}
