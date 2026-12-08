package org.bank.common.security.client;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of {@code POST /internal/v1/auth/token}: a registered service exchanges its credentials for a short-lived token. */
public record ServiceTokenRequest(
        @NotBlank @Size(max = 100) String clientId,
        @NotBlank @Size(max = 200) String clientSecret) {

    /** Keeps the secret out of logs and exception messages. */
    @Override
    public String toString() {
        return "ServiceTokenRequest[clientId=" + clientId + ", clientSecret=***]";
    }
}
