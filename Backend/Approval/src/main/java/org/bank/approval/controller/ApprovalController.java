package org.bank.approval.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.bank.approval.config.OpenApiConfig;
import org.bank.approval.repository.ApprovalSearchCriteria;
import org.bank.approval.service.ApprovalService;
import org.bank.common.dto.request.CreateApprovalTaskRequest;
import org.bank.common.dto.request.DecideApprovalRequest;
import org.bank.common.dto.response.ApprovalTaskResponse;
import org.bank.common.dto.response.ApprovalTaskSummaryResponse;
import org.bank.common.dto.response.PageResponse;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.Set;
import java.util.UUID;

@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/approvals/tasks")
@Tag(name = "Approval tasks", description = "Maker-checker tasks for high-risk operations. Requires a bearer token; the "
        + "permission needed is listed per operation. The checker can never be the maker (ADR-005).")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class ApprovalController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "decidedAt", "status", "amount");
    // Matches approvals_branch_status_idx / approvals_pending_inbox_idx (newest first, no sort step).
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
    // The inbox works oldest first so the longest-waiting task is on top.
    private static final Sort INBOX_SORT = Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id"));

    private final ApprovalService service;

    @PostMapping
    @Operation(summary = "Submit an operation for approval",
            description = "Permission: APPROVAL_CREATE. The policy must be enabled and require a checker; a policy with a "
                    + "threshold needs amount and currency at or above it (otherwise 422). 409 when the same operation on the "
                    + "same record already has a pending task. 201 with a Location header.")
    @PreAuthorize("hasAuthority('APPROVAL_CREATE')")
    public ResponseEntity<ApprovalTaskResponse> create(@Valid @RequestBody CreateApprovalTaskRequest request) {
        ApprovalTaskResponse created = service.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping("/inbox")
    @Operation(summary = "Checker inbox",
            description = "Permission: APPROVAL_DECIDE. Pending tasks of the caller's branch (all branches for a branch-bypass "
                    + "role), excluding tasks the caller submitted. Oldest first; page size is capped at 100. "
                    + "Sortable fields: createdAt, amount.")
    @PreAuthorize("hasAuthority('APPROVAL_DECIDE')")
    public PageResponse<ApprovalTaskSummaryResponse> inbox(@ParameterObject Pageable pageable) {
        return service.inbox(SafePageable.restrict(pageable, Set.of("createdAt", "amount"), INBOX_SORT));
    }

    @GetMapping
    @Operation(summary = "Search approval tasks",
            description = "Permission: APPROVAL_VIEW. Restricted to the caller's branch unless the caller has a branch-bypass "
                    + "role. Newest first; page size is capped at 100. Sortable fields: createdAt, decidedAt, status, amount.")
    @PreAuthorize("hasAuthority('APPROVAL_VIEW')")
    public PageResponse<ApprovalTaskSummaryResponse> search(@ParameterObject @Valid ApprovalSearchCriteria criteria,
                                                            @ParameterObject Pageable pageable) {
        return service.search(criteria, SafePageable.restrict(pageable, SORTABLE, DEFAULT_SORT));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get an approval task", description = "Permission: APPROVAL_VIEW. 404 outside the caller's branch.")
    @PreAuthorize("hasAuthority('APPROVAL_VIEW')")
    public ApprovalTaskResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "Approve a pending task",
            description = "Permission: APPROVAL_DECIDE. The checker must be a different user than the maker. The reason is "
                    + "mandatory. APPROVED is final; the originating service learns about it from the approval.approved event.")
    @PreAuthorize("hasAuthority('APPROVAL_DECIDE')")
    public ApprovalTaskResponse approve(@PathVariable UUID id, @Valid @RequestBody DecideApprovalRequest request) {
        return service.approve(id, request);
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "Reject a pending task",
            description = "Permission: APPROVAL_DECIDE. The checker must be a different user than the maker. The reason is "
                    + "mandatory. REJECTED is final.")
    @PreAuthorize("hasAuthority('APPROVAL_DECIDE')")
    public ApprovalTaskResponse reject(@PathVariable UUID id, @Valid @RequestBody DecideApprovalRequest request) {
        return service.reject(id, request);
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel a pending task",
            description = "Permission: APPROVAL_CREATE. Only the user who submitted the task can withdraw it, and only while "
                    + "it is PENDING.")
    @PreAuthorize("hasAuthority('APPROVAL_CREATE')")
    public ApprovalTaskResponse cancel(@PathVariable UUID id, @Valid @RequestBody DecideApprovalRequest request) {
        return service.cancel(id, request);
    }
}
