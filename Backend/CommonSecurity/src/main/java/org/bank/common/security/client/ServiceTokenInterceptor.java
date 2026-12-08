package org.bank.common.security.client;

import org.bank.common.security.correlation.CorrelationIds;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;

/**
 * Authenticates an outbound call as the service itself (not as the end user) and propagates the correlation id.
 * Any caller token already on the request is replaced.
 */
public class ServiceTokenInterceptor implements ClientHttpRequestInterceptor {

    private final ServiceTokenProvider tokens;

    public ServiceTokenInterceptor(ServiceTokenProvider tokens) {
        this.tokens = tokens;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        request.getHeaders().setBearerAuth(tokens.token());
        String correlationId = MDC.get(CorrelationIds.MDC_KEY);
        if (correlationId != null && !request.getHeaders().containsHeader(CorrelationIds.HEADER)) {
            request.getHeaders().set(CorrelationIds.HEADER, correlationId);
        }
        request.getHeaders().remove(HttpHeaders.COOKIE);
        ClientHttpResponse response = execution.execute(request, body);
        if (response.getStatusCode().value() == 401) {
            tokens.invalidate();
        }
        return response;
    }
}
