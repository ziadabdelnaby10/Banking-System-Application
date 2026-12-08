package org.bank.common.security.client;

import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Obtains and caches the access token a service uses for calls that have no user behind them (client-credentials style).
 * The token is renewed shortly before it expires. A failure to obtain one surfaces as a
 * {@link ResourceAccessException}, so callers treat it like any other unreachable dependency and fail closed.
 *
 * <p>The supplied {@link RestClient} must already point at the token URI's host (it may be load-balanced).
 */
public class ServiceTokenProvider {

    private static final Duration RENEW_BEFORE_EXPIRY = Duration.ofSeconds(30);

    private final RestClient client;
    private final String tokenUri;
    private final ServiceTokenRequest credentials;
    private final Clock clock;

    private String cachedToken;
    private Instant cachedUntil = Instant.MIN;

    public ServiceTokenProvider(RestClient client, String tokenUri, String clientId, String clientSecret, Clock clock) {
        this.client = client;
        this.tokenUri = tokenUri;
        this.credentials = new ServiceTokenRequest(clientId, clientSecret);
        this.clock = clock;
    }

    public synchronized String token() {
        Instant now = clock.instant();
        if (cachedToken != null && now.isBefore(cachedUntil)) {
            return cachedToken;
        }
        try {
            ServiceTokenResponse response = client.post().uri(tokenUri).body(credentials).retrieve().body(ServiceTokenResponse.class);
            if (response == null || response.accessToken() == null) {
                throw new ResourceAccessException("Identity returned no service token", new IOException("empty token response"));
            }
            cachedToken = response.accessToken();
            cachedUntil = now.plusSeconds(response.expiresIn()).minus(RENEW_BEFORE_EXPIRY);
            return cachedToken;
        } catch (ResourceAccessException e) {
            throw e;
        } catch (RestClientException e) {
            throw new ResourceAccessException("Could not obtain a service token for " + credentials.clientId(), new IOException(e));
        }
    }

    /** Forgets the cached token, e.g. after a callee rejected it. */
    public synchronized void invalidate() {
        cachedToken = null;
        cachedUntil = Instant.MIN;
    }
}
