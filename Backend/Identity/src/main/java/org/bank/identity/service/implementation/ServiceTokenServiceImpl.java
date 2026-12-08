package org.bank.identity.service.implementation;

import lombok.extern.slf4j.Slf4j;
import org.bank.common.exception.AuthenticationFailedException;
import org.bank.common.security.client.ServiceTokenResponse;
import org.bank.identity.config.ServiceClientsProperties;
import org.bank.identity.config.ServiceClientsProperties.ServiceClient;
import org.bank.identity.security.AccessTokenIssuer;
import org.bank.identity.service.ServiceTokenService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ServiceTokenServiceImpl implements ServiceTokenService {

    /** Hash of a throw-away value with the real cost, so an unknown client costs the same as a wrong secret. */
    private final String noMatchHash;

    private final Map<String, ServiceClient> clients;
    private final PasswordEncoder passwordEncoder;
    private final AccessTokenIssuer tokenIssuer;

    public ServiceTokenServiceImpl(ServiceClientsProperties properties, PasswordEncoder passwordEncoder,
                                   AccessTokenIssuer tokenIssuer) {
        this.clients = properties.serviceClients().stream()
                .collect(Collectors.toUnmodifiableMap(ServiceClient::clientId, Function.identity()));
        this.passwordEncoder = passwordEncoder;
        this.noMatchHash = passwordEncoder.encode(java.util.UUID.randomUUID().toString());
        this.tokenIssuer = tokenIssuer;
    }

    @Override
    public ServiceTokenResponse issue(String clientId, String clientSecret) {
        ServiceClient client = clients.get(clientId);
        boolean matches = passwordEncoder.matches(clientSecret, client != null ? client.secretHash() : noMatchHash);
        if (client == null || !matches) {
            log.warn("Service token refused for client '{}'", sanitize(clientId));
            throw AuthenticationFailedException.invalidCredentials();
        }
        AccessTokenIssuer.IssuedAccessToken token = tokenIssuer.issueForService(client);
        log.info("Service token issued to client '{}'", client.clientId());
        return new ServiceTokenResponse(token.value(), "Bearer", token.expiresInSeconds());
    }

    /** Client ids come from the request; strip anything that could forge a log line. */
    private static String sanitize(String value) {
        return value == null ? "" : value.replaceAll("[^A-Za-z0-9._:-]", "?");
    }
}
