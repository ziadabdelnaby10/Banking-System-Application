package org.bank.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SecurityHeadersWebFilterTest {

    private final SecurityHeadersWebFilter filter = new SecurityHeadersWebFilter();

    private MockServerWebExchange run(String path) {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path));
        WebFilterChain chain = ex -> {
            ex.getResponse().getHeaders().set("X-Frame-Options", "SAMEORIGIN");
            return ex.getResponse().setComplete();
        };
        filter.filter(exchange, chain).block();
        return exchange;
    }

    @Test
    void apiResponseGetsStrictHeadersAndDownstreamCannotWeakenThem() {
        var headers = run("/api/v1/accounts").getResponse().getHeaders();
        assertEquals("nosniff", headers.getFirst("X-Content-Type-Options"));
        assertEquals("DENY", headers.getFirst("X-Frame-Options"));
        assertEquals(SecurityHeadersWebFilter.API_CSP, headers.getFirst("Content-Security-Policy"));
        assertEquals("no-store", headers.getFirst("Cache-Control"));
    }

    @Test
    void swaggerUiKeepsBaseHeadersButNoCsp() {
        var headers = run("/swagger-ui.html").getResponse().getHeaders();
        assertEquals("nosniff", headers.getFirst("X-Content-Type-Options"));
        assertNull(headers.getFirst("Content-Security-Policy"));
    }
}
