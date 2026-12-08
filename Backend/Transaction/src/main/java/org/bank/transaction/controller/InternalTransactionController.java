package org.bank.transaction.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.bank.common.dto.response.RecordFactsResponse;
import org.bank.common.exception.ResourceNotFoundException;
import org.bank.transaction.config.OpenApiConfig;
import org.bank.transaction.repository.TransactionRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Service-to-service lookups for Approval. Not routed by the Gateway; needs a service token with {@code TRANSACTION_LOOKUP}. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/internal/v1/transactions")
@Tag(name = "Internal", description = "Service-to-service endpoints; not exposed through the Gateway.")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class InternalTransactionController {

    private final TransactionRepository transactions;

    @GetMapping("/{id}/facts")
    @Operation(summary = "Branch and amount of a transaction, for another service",
            description = "Permission: TRANSACTION_LOOKUP (service clients only). Not branch scoped; 404 when unknown.")
    @PreAuthorize("hasAuthority('TRANSACTION_LOOKUP')")
    public RecordFactsResponse facts(@PathVariable UUID id) {
        return transactions.findById(id)
                .map(t -> new RecordFactsResponse(t.getId(), t.getBranchCode(), t.getAmount(), t.getCurrency()))
                .orElseThrow(() -> new ResourceNotFoundException("Transaction", id));
    }
}
