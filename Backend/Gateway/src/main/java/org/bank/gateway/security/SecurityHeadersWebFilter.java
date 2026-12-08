package org.bank.gateway.security;

import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Sets browser-hardening headers on every Gateway response, including 401/403/429 produced before routing.
 * Values are overwritten (not appended) so a downstream service cannot weaken them.
 * The strict CSP is skipped for the Swagger UI, which needs inline scripts.
 */
@Component
public class SecurityHeadersWebFilter implements WebFilter, Ordered {

    static final String API_CSP = "default-src 'none'; frame-ancestors 'none'";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        exchange.getResponse().beforeCommit(() -> {
            HttpHeaders headers = exchange.getResponse().getHeaders();
            headers.set("X-Content-Type-Options", "nosniff");
            headers.set("X-Frame-Options", "DENY");
            headers.set("Referrer-Policy", "strict-origin-when-cross-origin");
            headers.set("Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=()");
            headers.set("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
            if (path.startsWith("/api/") || path.startsWith("/.well-known/")) {
                headers.set("Content-Security-Policy", API_CSP);
                headers.set(HttpHeaders.CACHE_CONTROL, "no-store");
            }
            return Mono.empty();
        });
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
