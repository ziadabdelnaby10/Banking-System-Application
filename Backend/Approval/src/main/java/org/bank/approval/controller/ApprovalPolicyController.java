package org.bank.approval.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.bank.approval.config.OpenApiConfig;
import org.bank.approval.service.ApprovalPolicyService;
import org.bank.approval.service.PolicyHistory;
import org.bank.common.dto.request.UpdateApprovalPolicyRequest;
import org.bank.common.dto.response.ApprovalPolicyResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/approvals/policies")
@Tag(name = "Approval policies", description = "Rules that decide which operations need a checker and from which amount. "
        + "Requires a bearer token; the permission needed is listed per operation.")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class ApprovalPolicyController {

    private static final String CODE_PATTERN = "[A-Z0-9_]+";
    private static final String CODE_MESSAGE = "must be an upper-case policy code";

    private final ApprovalPolicyService service;

    @GetMapping
    @Operation(summary = "List approval policies", description = "Permission: APPROVAL_VIEW. Ordered by policy code.")
    @PreAuthorize("hasAuthority('APPROVAL_VIEW')")
    public List<ApprovalPolicyResponse> list() {
        return service.list();
    }

    @GetMapping("/{policyCode}")
    @Operation(summary = "Get an approval policy", description = "Permission: APPROVAL_VIEW.")
    @PreAuthorize("hasAuthority('APPROVAL_VIEW')")
    public ApprovalPolicyResponse get(
            @PathVariable @Size(max = 80) @Pattern(regexp = CODE_PATTERN, message = CODE_MESSAGE) String policyCode) {
        return service.get(policyCode);
    }

    @GetMapping("/{policyCode}/history")
    @Operation(summary = "Policy change history", description = "Permission: APPROVAL_POLICY_MANAGE. Newest first.")
    @PreAuthorize("hasAuthority('APPROVAL_POLICY_MANAGE')")
    public List<PolicyHistory.Entry> history(
            @PathVariable @Size(max = 80) @Pattern(regexp = CODE_PATTERN, message = CODE_MESSAGE) String policyCode) {
        return service.history(policyCode);
    }

    @PutMapping("/{policyCode}")
    @Operation(summary = "Update an approval policy",
            description = "Permission: APPROVAL_POLICY_MANAGE. Replaces description, threshold and the two switches. A null "
                    + "threshold means every request needs approval. Only affects tasks created afterwards.")
    @PreAuthorize("hasAuthority('APPROVAL_POLICY_MANAGE')")
    public ApprovalPolicyResponse update(
            @PathVariable @Size(max = 80) @Pattern(regexp = CODE_PATTERN, message = CODE_MESSAGE) String policyCode,
            @Valid @RequestBody UpdateApprovalPolicyRequest request) {
        return service.update(policyCode, request);
    }
}
