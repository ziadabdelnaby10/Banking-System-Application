package org.bank.identity.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Registered service clients (client-credentials). Each client gets a fixed id (it becomes the token subject and the
 * actor recorded by the callee), a bcrypt hash of its secret and exactly the permissions it needs.
 * Hashes come from the environment, never from source; an empty list disables service tokens.
 */
@Validated
@ConfigurationProperties(prefix = "bank.identity")
public record ServiceClientsProperties(@DefaultValue List<@Valid ServiceClient> serviceClients) {

    /**
     * @param clientId    name the service presents, e.g. {@code transaction-service}
     * @param id          stable UUID used as the token subject
     * @param secretHash  bcrypt hash of the client secret
     * @param permissions authorities carried by the token
     */
    public record ServiceClient(@NotBlank String clientId,
                                @NotNull UUID id,
                                @NotBlank String secretHash,
                                @NotEmpty Set<@NotBlank String> permissions) {

        @Override
        public String toString() {
            return "ServiceClient[clientId=" + clientId + ", id=" + id + ", permissions=" + permissions + "]";
        }
    }
}
