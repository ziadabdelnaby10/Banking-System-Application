package org.bank.identity.service;

import org.bank.common.security.client.ServiceTokenResponse;

/** Issues short-lived access tokens to registered service clients. */
public interface ServiceTokenService {

    /**
     * @throws org.bank.common.exception.AuthenticationFailedException when the client is unknown or the secret is wrong
     *                                                                (the two cases are indistinguishable to the caller)
     */
    ServiceTokenResponse issue(String clientId, String clientSecret);
}
