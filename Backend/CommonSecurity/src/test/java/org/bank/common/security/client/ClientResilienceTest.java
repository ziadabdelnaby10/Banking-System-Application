package org.bank.common.security.client;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.bank.common.exception.GatewayUnavailableException;
import org.bank.common.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ClientResilienceTest {

    private static final ClientResilience.Settings FAST =
            new ClientResilience.Settings(50f, 4, 4, Duration.ofSeconds(30), 1, Duration.ofMillis(1));

    @Test
    void opensAfterRepeatedFailuresAndThenFailsWithoutCallingTheService() {
        ClientResilience resilience = new ClientResilience("Ledger service", FAST);
        AtomicInteger calls = new AtomicInteger();
        for (int i = 0; i < 4; i++) {
            assertThrows(GatewayUnavailableException.class, () -> resilience.call(() -> {
                calls.incrementAndGet();
                throw new GatewayUnavailableException("Ledger service");
            }));
        }
        assertEquals(CircuitBreaker.State.OPEN, resilience.state());

        assertThrows(GatewayUnavailableException.class, () -> resilience.call(() -> {
            calls.incrementAndGet();
            return "never";
        }));
        assertEquals(4, calls.get(), "the open circuit must not reach the service");
    }

    @Test
    void businessAnswersDoNotCountAsFailures() {
        ClientResilience resilience = new ClientResilience("Account service", FAST);
        for (int i = 0; i < 10; i++) {
            assertThrows(ResourceNotFoundException.class, () -> resilience.call(() -> {
                throw new ResourceNotFoundException("Account", "x");
            }));
        }
        assertEquals(CircuitBreaker.State.CLOSED, resilience.state());
    }

    @Test
    void retriesUnavailableCallsUpToMaxAttempts() {
        ClientResilience resilience = new ClientResilience("Account service", FAST.withMaxAttempts(3));
        AtomicInteger calls = new AtomicInteger();

        String result = resilience.call(() -> {
            if (calls.incrementAndGet() < 3) {
                throw new GatewayUnavailableException("Account service");
            }
            return "ok";
        });

        assertEquals("ok", result);
        assertEquals(3, calls.get());
    }

    @Test
    void doesNotRetryBusinessAnswers() {
        ClientResilience resilience = new ClientResilience("Account service", FAST.withMaxAttempts(3));
        AtomicInteger calls = new AtomicInteger();

        assertThrows(ResourceNotFoundException.class, () -> resilience.call(() -> {
            calls.incrementAndGet();
            throw new ResourceNotFoundException("Account", "x");
        }));
        assertEquals(1, calls.get());
    }
}
