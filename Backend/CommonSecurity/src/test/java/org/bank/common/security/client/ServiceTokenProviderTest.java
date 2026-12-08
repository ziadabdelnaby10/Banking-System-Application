package org.bank.common.security.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ServiceTokenProviderTest {

    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
    private final Clock clock = new Clock() {
        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/token", exchange -> {
            byte[] body = ("{\"accessToken\":\"token-" + calls.incrementAndGet() + "\",\"tokenType\":\"Bearer\",\"expiresIn\":300}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private ServiceTokenProvider provider(String baseUrl) {
        return new ServiceTokenProvider(RestClient.builder().baseUrl(baseUrl).build(), "/token", "svc", "secret", clock);
    }

    @Test
    void cachesTheTokenUntilJustBeforeItExpires() {
        ServiceTokenProvider provider = provider("http://127.0.0.1:" + server.getAddress().getPort());

        assertEquals("token-1", provider.token());
        now.set(now.get().plus(Duration.ofSeconds(200)));
        assertEquals("token-1", provider.token());
        assertEquals(1, calls.get());

        now.set(now.get().plus(Duration.ofSeconds(80)));
        assertNotEquals("token-1", provider.token(), "within 30 s of expiry the token is renewed");
        assertEquals(2, calls.get());
    }

    @Test
    void invalidateForcesANewToken() {
        ServiceTokenProvider provider = provider("http://127.0.0.1:" + server.getAddress().getPort());
        provider.token();
        provider.invalidate();
        provider.token();
        assertEquals(2, calls.get());
    }

    @Test
    void anUnreachableIdentityFailsClosedAsAResourceAccessException() {
        ServiceTokenProvider provider = provider("http://127.0.0.1:1");
        assertThrows(ResourceAccessException.class, provider::token);
    }

    @Test
    void theSecretNeverAppearsInToStringOutput() {
        assertEquals("ServiceTokenRequest[clientId=svc, clientSecret=***]", new ServiceTokenRequest("svc", "secret").toString());
    }
}
