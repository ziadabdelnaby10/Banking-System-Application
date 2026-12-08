package org.bank.account.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.bank.account.config.OpenApiConfig;
import org.bank.account.repository.AccountRepository;
import org.bank.common.dto.response.RecordFactsResponse;
import org.bank.common.exception.ResourceNotFoundException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Service-to-service lookups for Approval. Not routed by the Gateway; needs a service token with {@code ACCOUNT_LOOKUP}. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/internal/v1/accounts")
@Tag(name = "Internal", description = "Service-to-service endpoints; not exposed through the Gateway.")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class InternalAccountController {

    private final AccountRepository accounts;

    @GetMapping("/{id}/facts")
    @Operation(summary = "Branch of an account, for another service",
            description = "Permission: ACCOUNT_LOOKUP (service clients only). Not branch scoped; 404 when unknown.")
    @PreAuthorize("hasAuthority('ACCOUNT_LOOKUP')")
    public RecordFactsResponse facts(@PathVariable UUID id) {
        return accounts.findById(id)
                .map(a -> new RecordFactsResponse(a.getId(), a.getBranchCode(), null, null))
                .orElseThrow(() -> new ResourceNotFoundException("Account", id));
    }
}
