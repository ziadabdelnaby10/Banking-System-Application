package org.bank.common.security.idempotency;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.bank.common.error.ApiErrorDetail;
import org.bank.common.error.ErrorCode;
import org.bank.common.security.correlation.CorrelationIds;
import org.bank.common.security.web.SecurityErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Makes POST requests safe to retry. A client sends {@code Idempotency-Key}; the first request runs and its
 * 2xx response is stored for the caller. A retry with the same key and the same request returns the stored
 * response (header {@code Idempotent-Replayed: true}) without running the handler again.
 * <ul>
 *   <li>same key, different method/path/body: 422</li>
 *   <li>same key while the first request is still running: 409</li>
 *   <li>first request failed (non-2xx or exception): the key is released, so a retry runs normally</li>
 * </ul>
 * Without the header the request passes through untouched. Keys are scoped per authenticated caller.
 * Must run after Spring Security so the caller is known.
 */
public class IdempotencyFilter extends OncePerRequestFilter {

    public static final String HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private static final Logger log = LoggerFactory.getLogger(IdempotencyFilter.class);
    private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9._:-]{8,128}");
    /** Response headers worth replaying; others (correlation id, security headers) are regenerated. */
    private static final List<String> REPLAYED_HEADERS = List.of("Location", "X-Approval-Task-Id");

    private final IdempotencyStore store;
    private final IdempotencyProperties properties;
    private final JsonMapper jsonMapper;
    private final AntPathMatcher matcher = new AntPathMatcher();

    public IdempotencyFilter(IdempotencyStore store, IdempotencyProperties properties, JsonMapper jsonMapper) {
        this.store = store;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!"POST".equals(request.getMethod()) || request.getHeader(HEADER) == null) {
            return true;
        }
        String path = request.getRequestURI();
        return properties.excludePaths().stream().anyMatch(pattern -> matcher.match(pattern, path));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader(HEADER);
        if (!VALID_KEY.matcher(key).matches()) {
            writeError(request, response, ErrorCode.BAD_REQUEST,
                    "Idempotency-Key must be 8-128 characters of letters, digits, '.', '_', ':' or '-'");
            return;
        }
        String owner = currentOwner();
        if (owner == null) {
            chain.doFilter(request, response);
            return;
        }

        byte[] body = request.getInputStream().readNBytes(properties.maxBodyBytes() + 1);
        if (body.length > properties.maxBodyBytes()) {
            response.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
            return;
        }
        String hash = hash(request, body);

        if (!store.claim(owner, key, hash, properties.ttl(), properties.inProgressTtl())) {
            handleExisting(request, response, owner, key, hash);
            return;
        }

        ContentCachingResponseWrapper wrapped = new ContentCachingResponseWrapper(response);
        boolean finished = false;
        try {
            chain.doFilter(new CachedBodyRequest(request, body), wrapped);
            int status = wrapped.getStatus();
            if (status >= 200 && status < 300) {
                store.complete(owner, key, status, headersOf(wrapped), wrapped.getContentType(),
                        new String(wrapped.getContentAsByteArray(), StandardCharsets.UTF_8));
            } else {
                store.release(owner, key);
            }
            finished = true;
        } finally {
            if (!finished) {
                releaseQuietly(owner, key);
            }
            wrapped.copyBodyToResponse();
        }
    }

    private void handleExisting(HttpServletRequest request, HttpServletResponse response, String owner, String key,
                                String hash) throws IOException {
        var existing = store.find(owner, key);
        if (existing.isEmpty()) {
            // Expired between the claim and the read; ask the client to retry.
            writeError(request, response, ErrorCode.DUPLICATE_RESOURCE, "Request with this Idempotency-Key is busy, retry");
            return;
        }
        var entry = existing.get();
        if (!entry.requestHash().equals(hash)) {
            writeError(request, response, ErrorCode.VALIDATION_FAILED,
                    "Idempotency-Key was already used for a different request");
            return;
        }
        if (!entry.completed()) {
            writeError(request, response, ErrorCode.DUPLICATE_RESOURCE,
                    "A request with this Idempotency-Key is still being processed");
            return;
        }
        response.setStatus(entry.responseStatus());
        response.setHeader(REPLAYED_HEADER, "true");
        if (entry.responseHeaders() != null) {
            for (String line : entry.responseHeaders().split("\n")) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    response.setHeader(line.substring(0, colon), line.substring(colon + 1).trim());
                }
            }
        }
        if (entry.contentType() != null) {
            response.setContentType(entry.contentType());
        }
        if (entry.responseBody() != null && !entry.responseBody().isEmpty()) {
            response.getOutputStream().write(entry.responseBody().getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String headersOf(ContentCachingResponseWrapper response) {
        StringBuilder out = new StringBuilder();
        for (String name : REPLAYED_HEADERS) {
            String value = response.getHeader(name);
            if (value != null && value.indexOf('\n') < 0 && value.indexOf('\r') < 0) {
                out.append(name).append(": ").append(value).append('\n');
            }
        }
        return out.toString();
    }

    private static String currentOwner() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return null;
        }
        return auth.getName();
    }

    private static String hash(HttpServletRequest request, byte[] body) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update((request.getMethod() + ' ' + request.getRequestURI() + '?'
                    + (request.getQueryString() == null ? "" : request.getQueryString()) + '\n')
                    .getBytes(StandardCharsets.UTF_8));
            digest.update(body);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void releaseQuietly(String owner, String key) {
        try {
            store.release(owner, key);
        } catch (RuntimeException e) {
            log.warn("Could not release idempotency key after failure; it expires on its own", e);
        }
    }

    private void writeError(HttpServletRequest request, HttpServletResponse response, ErrorCode code, String message)
            throws IOException {
        ApiErrorDetail body = SecurityErrors.body(code, message, request.getRequestURI(), CorrelationIds.current());
        response.setStatus(body.status());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getOutputStream().write(jsonMapper.writeValueAsBytes(body));
    }

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return true;
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }
}
