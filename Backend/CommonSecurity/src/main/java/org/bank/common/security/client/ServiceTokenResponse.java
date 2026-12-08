package org.bank.common.security.client;

/** A signed access token for a service client; {@code expiresIn} is in seconds. */
public record ServiceTokenResponse(String accessToken, String tokenType, long expiresIn) {

    @Override
    public String toString() {
        return "ServiceTokenResponse[tokenType=" + tokenType + ", expiresIn=" + expiresIn + "]";
    }
}
