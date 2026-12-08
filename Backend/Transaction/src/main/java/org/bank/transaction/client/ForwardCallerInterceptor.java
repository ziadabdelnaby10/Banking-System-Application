package org.bank.transaction.client;

import org.bank.common.security.correlation.CorrelationIds;
import org.bank.common.security.principal.BankAuthenticationToken;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;

/**
 * Calls made on behalf of a user carry that user's token (so the callee applies the user's permissions and branch
 * scope) and the current correlation id (so one request can be traced across services).
 */
public class ForwardCallerInterceptor implements ClientHttpRequestInterceptor {

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof BankAuthenticationToken token) {
            request.getHeaders().setBearerAuth(token.getToken().getTokenValue());
        }
        String correlationId = MDC.get(CorrelationIds.MDC_KEY);
        if (correlationId != null && !request.getHeaders().containsHeader(CorrelationIds.HEADER)) {
            request.getHeaders().set(CorrelationIds.HEADER, correlationId);
        }
        request.getHeaders().remove(HttpHeaders.COOKIE);
        return execution.execute(request, body);
    }
}
