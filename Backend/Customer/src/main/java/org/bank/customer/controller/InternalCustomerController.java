package org.bank.customer.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.bank.common.dto.response.CustomerContactResponse;
import org.bank.common.dto.response.CustomerEligibilityResponse;
import org.bank.common.exception.ResourceNotFoundException;
import org.bank.customer.config.OpenApiConfig;
import org.bank.customer.repository.CustomerRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Service-to-service lookups. Not routed by the Gateway; callers present a client-credentials token that carries
 * {@code CUSTOMER_LOOKUP}. Not branch scoped: the caller decides what the branch means for its own rule.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/internal/v1/customers")
@Tag(name = "Internal", description = "Service-to-service endpoints; not exposed through the Gateway.")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class InternalCustomerController {

    private final CustomerRepository customers;

    @GetMapping("/{id}/contact")
    @Operation(summary = "Customer contact details for Notification",
            description = "Permission: CUSTOMER_CONTACT_LOOKUP (service clients only). Unmasked email and phone; email is null for "
                    + "customers registered before it became mandatory. 404 when unknown.")
    @PreAuthorize("hasAuthority('CUSTOMER_CONTACT_LOOKUP')")
    public CustomerContactResponse contact(@PathVariable UUID id) {
        return customers.findById(id)
                .map(c -> new CustomerContactResponse(c.getId(), c.getCustomerNo(), c.getFullName(), c.getStatus(),
                        c.getBranchCode(), c.getEmail(), c.getPhone()))
                .orElseThrow(() -> new ResourceNotFoundException("Customer", id));
    }

    @GetMapping("/{id}/eligibility")
    @Operation(summary = "Customer standing for another service",
            description = "Permission: CUSTOMER_LOOKUP (service clients only). Returns status, KYC status and branch; 404 when unknown.")
    @PreAuthorize("hasAuthority('CUSTOMER_LOOKUP')")
    public CustomerEligibilityResponse eligibility(@PathVariable UUID id) {
        return customers.findById(id)
                .map(c -> new CustomerEligibilityResponse(c.getId(), c.getCustomerNo(), c.getStatus(), c.getKycStatus(),
                        c.getBranchCode()))
                .orElseThrow(() -> new ResourceNotFoundException("Customer", id));
    }
}
