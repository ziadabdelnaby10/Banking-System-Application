package org.bank.audit.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.bank.audit.config.OpenApiConfig;
import org.bank.audit.repository.AuditSearchCriteria;
import org.bank.audit.service.AuditChainService;
import org.bank.audit.service.AuditCheckpointService;
import org.bank.common.exception.BusinessRuleException;
import org.bank.audit.service.AuditService;
import org.bank.common.dto.request.RecordAuditEventRequest;
import org.bank.common.dto.response.AuditChainVerificationResponse;
import org.bank.common.dto.response.AuditLogResponse;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.Set;

@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/audit")
@Tag(name = "Audit trail", description = "Append-only audit records linked in a SHA-256 hash chain. Requires a bearer "
        + "token; the permission needed is listed per operation. Records can be added and read, never changed or deleted.")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class AuditController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "action", "entityType", "sourceService");
    // Matches audit_logs_created_at_idx (newest first, no sort step).
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final AuditService auditService;
    private final AuditChainService chainService;
    private final AuditCheckpointService checkpointService;

    @PostMapping("/events")
    @Operation(summary = "Append an audit record",
            description = "Permission: AUDIT_RECORD. Sensitive payload keys (password, token, national id, ...) are redacted "
                    + "before storage. 201 with a Location header.")
    @PreAuthorize("hasAuthority('AUDIT_RECORD')")
    public ResponseEntity<AuditLogResponse> record(@Valid @RequestBody RecordAuditEventRequest request) {
        AuditLogResponse created = auditService.record(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping("/events")
    @Operation(summary = "Search audit records",
            description = "Permission: AUDIT_VIEW. Newest first; page size is capped at 100. Sortable fields: createdAt, "
                    + "action, entityType, sourceService. 'from' is inclusive and 'to' exclusive.")
    @PreAuthorize("hasAuthority('AUDIT_VIEW')")
    public PageResponse<AuditLogResponse> search(@ParameterObject @Valid AuditSearchCriteria criteria,
                                                 @ParameterObject Pageable pageable) {
        return auditService.search(criteria, SafePageable.restrict(pageable, SORTABLE, DEFAULT_SORT));
    }

    @GetMapping("/events/{id}")
    @Operation(summary = "Get an audit record", description = "Permission: AUDIT_VIEW.")
    @PreAuthorize("hasAuthority('AUDIT_VIEW')")
    public AuditLogResponse get(@PathVariable @Positive Long id) {
        return auditService.get(id);
    }

    @GetMapping("/entities/{entityType}/{entityId}/trail")
    @Operation(summary = "History of one business record",
            description = "Permission: AUDIT_VIEW. Every audit record about the given entity, newest first.")
    @PreAuthorize("hasAuthority('AUDIT_VIEW')")
    public PageResponse<AuditLogResponse> trail(@PathVariable @NotBlank @Size(max = 80) String entityType,
                                                @PathVariable @NotBlank @Size(max = 64) String entityId,
                                                @ParameterObject Pageable pageable) {
        AuditSearchCriteria criteria = new AuditSearchCriteria(entityType, entityId, null, null, null, null, null, null);
        return auditService.search(criteria, SafePageable.restrict(pageable, SORTABLE, DEFAULT_SORT));
    }

    @GetMapping("/verify")
    @Operation(summary = "Verify the hash chain",
            description = "Permission: AUDIT_VERIFY. Recomputes the chain between two record ids (the whole trail when "
                    + "omitted) and reports the first record that was modified or whose link is broken.")
    @PreAuthorize("hasAuthority('AUDIT_VERIFY')")
    public AuditChainVerificationResponse verify(@RequestParam(required = false) @Positive Long fromId,
                                                 @RequestParam(required = false) @Positive Long toId) {
        return chainService.verify(fromId, toId);
    }

    @GetMapping("/verify/checkpoints")
    @Operation(summary = "Verify the signed checkpoints",
            description = "Permission: AUDIT_VERIFY. Checks every checkpoint signature and that the record it points to "
                    + "still exists with the same hash, which detects removed or rewritten records that a chain check alone "
                    + "would miss. 422 when no signing key is configured.")
    @PreAuthorize("hasAuthority('AUDIT_VERIFY')")
    public AuditCheckpointService.Verification verifyCheckpoints() {
        if (!checkpointService.canSign()) {
            throw new BusinessRuleException("Checkpoint signing is not configured (bank.audit.integrity.signing-key)");
        }
        return checkpointService.verify();
    }
}
