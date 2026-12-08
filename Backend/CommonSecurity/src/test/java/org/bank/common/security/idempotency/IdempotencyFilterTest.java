package org.bank.common.security.idempotency;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

class IdempotencyFilterTest {

    private static final String KEY = "key-00000001";

    private final InMemoryStore store = new InMemoryStore();
    private final AtomicInteger handlerCalls = new AtomicInteger();
    private IdempotencyFilter filter;

    @BeforeEach
    void setUp() {
        filter = new IdempotencyFilter(store, new IdempotencyProperties(true, null, null, 0, null, null), JsonMapper.builder().build());
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("teller1", "n", "ROLE_X"));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletResponse post(String path, String key, String body, int status) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setRequestURI(path);
        if (key != null) {
            request.addHeader(IdempotencyFilter.HEADER, key);
        }
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> {
            handlerCalls.incrementAndGet();
            var http = (jakarta.servlet.http.HttpServletResponse) res;
            http.setStatus(status);
            http.setHeader("Location", "/api/v1/things/" + handlerCalls.get());
            http.setContentType("application/json");
            res.getOutputStream().write(("{\"n\":" + handlerCalls.get() + "}").getBytes(StandardCharsets.UTF_8));
        };
        filter.doFilter(request, response, chain);
        return response;
    }

    @Test
    void replayReturnsStoredResponseWithoutRunningHandlerAgain() throws Exception {
        var first = post("/api/v1/things", KEY, "{\"a\":1}", 201);
        var second = post("/api/v1/things", KEY, "{\"a\":1}", 201);
        assertAll(
                () -> assertEquals(1, handlerCalls.get()),
                () -> assertEquals(201, second.getStatus()),
                () -> assertEquals(first.getContentAsString(), second.getContentAsString()),
                () -> assertEquals("true", second.getHeader(IdempotencyFilter.REPLAYED_HEADER)),
                () -> assertEquals(first.getHeader("Location"), second.getHeader("Location")));
    }

    @Test
    void sameKeyWithDifferentBodyIsRejected() throws Exception {
        post("/api/v1/things", KEY, "{\"a\":1}", 201);
        var second = post("/api/v1/things", KEY, "{\"a\":2}", 201);
        assertAll(() -> assertEquals(422, second.getStatus()), () -> assertEquals(1, handlerCalls.get()));
    }

    @Test
    void failedFirstAttemptReleasesTheKey() throws Exception {
        post("/api/v1/things", KEY, "{\"a\":1}", 422);
        var retry = post("/api/v1/things", KEY, "{\"a\":1}", 201);
        assertAll(() -> assertEquals(201, retry.getStatus()), () -> assertEquals(2, handlerCalls.get()));
    }

    @Test
    void keyStillRunningGives409() throws Exception {
        store.claim("teller1", KEY, "other", Duration.ofHours(1), Duration.ofMinutes(2));
        var response = post("/api/v1/things", KEY, "{\"a\":1}", 201);
        assertEquals(422, response.getStatus(), "different hash is reported before the busy state");
        store.entries.clear();
        store.claim("teller1", KEY, hashOf("/api/v1/things", "{\"a\":1}"), Duration.ofHours(1), Duration.ofMinutes(2));
        assertEquals(409, post("/api/v1/things", KEY, "{\"a\":1}", 201).getStatus());
    }

    @Test
    void requestsWithoutHeaderOrOnExcludedPathsPassThrough() throws Exception {
        post("/api/v1/things", null, "{}", 201);
        post("/api/v1/auth/login", KEY, "{}", 200);
        post("/api/v1/auth/login", KEY, "{}", 200);
        assertAll(() -> assertEquals(3, handlerCalls.get()), () -> assertEquals(0, store.entries.size()));
    }

    @Test
    void malformedKeyIsRejected() throws Exception {
        assertEquals(400, post("/api/v1/things", "short", "{}", 201).getStatus());
    }

    @Test
    void keysAreScopedPerCaller() throws Exception {
        post("/api/v1/things", KEY, "{}", 201);
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("teller2", "n", "ROLE_X"));
        post("/api/v1/things", KEY, "{}", 201);
        assertEquals(2, handlerCalls.get());
    }

    private String hashOf(String path, String body) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setRequestURI(path);
        var digest = java.security.MessageDigest.getInstance("SHA-256");
        digest.update(("POST " + path + "?\n").getBytes(StandardCharsets.UTF_8));
        digest.update(body.getBytes(StandardCharsets.UTF_8));
        return java.util.HexFormat.of().formatHex(digest.digest());
    }

    /** Map-backed store so the filter logic is tested without a database. */
    private static final class InMemoryStore extends IdempotencyStore {
        final Map<String, Entry> entries = new HashMap<>();

        InMemoryStore() {
            super(null);
        }

        @Override
        public boolean claim(String owner, String key, String hash, Duration ttl, Duration inProgressTtl) {
            return entries.putIfAbsent(owner + "|" + key, new Entry(hash, false, 0, null, null, null)) == null;
        }

        @Override
        public Optional<Entry> find(String owner, String key) {
            return Optional.ofNullable(entries.get(owner + "|" + key));
        }

        @Override
        public void complete(String owner, String key, int status, String headers, String contentType, String body) {
            Entry old = entries.get(owner + "|" + key);
            entries.put(owner + "|" + key, new Entry(old.requestHash(), true, status, headers, contentType, body));
        }

        @Override
        public void release(String owner, String key) {
            entries.remove(owner + "|" + key);
        }
    }
}
