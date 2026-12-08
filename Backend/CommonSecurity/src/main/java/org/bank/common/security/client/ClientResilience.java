package org.bank.common.security.client;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.bank.common.exception.GatewayUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Circuit breaker plus bounded retry for one downstream service.
 * <p>Only {@link GatewayUnavailableException} (the service could not be reached or failed) counts as a failure and is
 * retried. Business answers such as "not found" or "rejected" pass through untouched, so a Ledger that refuses a batch
 * never opens the circuit. While the circuit is open the call fails at once with a clean
 * {@link GatewayUnavailableException} instead of waiting for a timeout.
 * <p>Retry only calls that are safe to repeat (reads, or writes the receiver deduplicates).
 */
public final class ClientResilience {

    private static final Logger log = LoggerFactory.getLogger(ClientResilience.class);

    /**
     * @param failureRatePercent  failures out of the last {@code windowSize} calls that open the circuit
     * @param windowSize          number of recent calls looked at
     * @param minimumCalls        calls needed before the failure rate is judged
     * @param openFor             how long the circuit stays open before a trial call is allowed
     * @param maxAttempts         total tries per call (1 = no retry)
     * @param waitBetweenAttempts pause between tries
     */
    public record Settings(float failureRatePercent, int windowSize, int minimumCalls, Duration openFor,
                           int maxAttempts, Duration waitBetweenAttempts) {

        public static Settings defaults() {
            return new Settings(50f, 20, 10, Duration.ofSeconds(30), 1, Duration.ofMillis(200));
        }

        public Settings withMaxAttempts(int attempts) {
            return new Settings(failureRatePercent, windowSize, minimumCalls, openFor, attempts, waitBetweenAttempts);
        }
    }

    private final String service;
    private final CircuitBreaker breaker;
    private final Retry retry;

    public ClientResilience(String service, Settings settings) {
        this.service = service;
        this.breaker = CircuitBreaker.of(service, CircuitBreakerConfig.custom()
                .failureRateThreshold(settings.failureRatePercent())
                .slidingWindowSize(settings.windowSize())
                .minimumNumberOfCalls(settings.minimumCalls())
                .waitDurationInOpenState(settings.openFor())
                .permittedNumberOfCallsInHalfOpenState(3)
                .recordException(GatewayUnavailableException.class::isInstance)
                .build());
        this.retry = Retry.of(service, RetryConfig.custom()
                .maxAttempts(settings.maxAttempts())
                .waitDuration(settings.waitBetweenAttempts())
                .retryOnException(GatewayUnavailableException.class::isInstance)
                .build());
        breaker.getEventPublisher().onStateTransition(
                event -> log.warn("Circuit breaker for {} moved {}", service, event.getStateTransition()));
    }

    public <T> T call(Supplier<T> action) {
        Supplier<T> guarded = CircuitBreaker.decorateSupplier(breaker, action);
        try {
            return Retry.decorateSupplier(retry, guarded).get();
        } catch (CallNotPermittedException open) {
            throw new GatewayUnavailableException(service);
        }
    }

    public CircuitBreaker.State state() {
        return breaker.getState();
    }
}
