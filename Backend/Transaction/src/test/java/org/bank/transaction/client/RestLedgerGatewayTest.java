package org.bank.transaction.client;

import com.sun.net.httpserver.HttpServer;
import org.bank.common.dto.request.PostJournalBatchRequest;
import org.bank.common.exception.GatewayUnavailableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RestLedgerGatewayTest {

    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(4));
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private RestLedgerGateway gateway() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build());
        factory.setReadTimeout(Duration.ofMillis(300));
        return new RestLedgerGateway(RestClient.builder()
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                .requestFactory(factory)
                .build());
    }

    private static PostJournalBatchRequest request() {
        return new PostJournalBatchRequest("TXN-1", "transaction-service", "test", java.util.List.of());
    }

    @Test
    void retriesOnceThenReportsUnavailableWhenTheLedgerNeverAnswers() {
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            try {
                Thread.sleep(1_000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });

        assertThrows(GatewayUnavailableException.class, () -> gateway().post(request()));
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertEquals(2, calls.get(), "one retry, then give up"));
    }

    @Test
    void anOpenCircuitStopsCallsReachingTheLedger() {
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        var resilience = new org.bank.common.security.client.ClientResilience("Ledger service",
                new org.bank.common.security.client.ClientResilience.Settings(50f, 4, 4, Duration.ofSeconds(30), 1,
                        Duration.ofMillis(1)));
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build());
        factory.setReadTimeout(Duration.ofMillis(300));
        RestLedgerGateway gateway = new RestLedgerGateway(RestClient.builder()
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                .requestFactory(factory).build(), resilience);

        for (int i = 0; i < 4; i++) {
            assertThrows(GatewayUnavailableException.class, () -> gateway.post(request()));
        }
        int callsWhenOpened = calls.get();
        assertThrows(GatewayUnavailableException.class, () -> gateway.post(request()));

        assertEquals(callsWhenOpened, calls.get(), "no call once the circuit is open");
    }

    @Test
    void doesNotRetryWhenTheLedgerRejectsTheBatch() {
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            byte[] body = "{\"message\":\"unbalanced\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(422, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });

        assertThrows(org.bank.common.exception.LedgerRejectedException.class,
                () -> gateway().post(request()));
        assertEquals(1, calls.get());
    }
}
