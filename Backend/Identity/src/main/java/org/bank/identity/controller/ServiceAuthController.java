package org.bank.identity.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.bank.common.security.client.ServiceTokenRequest;
import org.bank.common.security.client.ServiceTokenResponse;
import org.bank.identity.service.ServiceTokenService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service-to-service token endpoint. It lives under {@code /internal} and is deliberately not routed by the Gateway:
 * only services on the private network (via Eureka) can reach it.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/internal/v1/auth")
@Tag(name = "Service authentication", description = "Internal: client-credentials tokens for services. Not exposed through the Gateway.")
public class ServiceAuthController {

    private final ServiceTokenService serviceTokens;

    @PostMapping("/token")
    @Operation(summary = "Exchange service credentials for a short-lived access token",
            description = "The token carries role SERVICE and only the permissions registered for the client.")
    public ResponseEntity<ServiceTokenResponse> token(@Valid @RequestBody ServiceTokenRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(serviceTokens.issue(request.clientId(), request.clientSecret()));
    }
}
