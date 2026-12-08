package org.bank.notification.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.bank.common.dto.request.CreateNotificationTemplateRequest;
import org.bank.common.dto.request.UpdateNotificationTemplateRequest;
import org.bank.common.dto.response.NotificationTemplateResponse;
import org.bank.common.dto.response.PageResponse;
import org.bank.notification.config.OpenApiConfig;
import org.bank.notification.service.NotificationTemplateService;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.bank.notification.service.TemplateHistory;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.Set;

@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/notification-templates")
@Tag(name = "Notification templates", description = "Message texts with {{placeholders}}, addressed by code. Requires a "
        + "bearer token; the permission needed is listed per operation.")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class NotificationTemplateController {

    private static final Set<String> SORTABLE = Set.of("code", "updatedAt");
    private static final Sort DEFAULT_SORT = Sort.by("code");
    private static final String CODE_PATTERN = "[A-Z0-9]+(_[A-Z0-9]+)*";

    private final NotificationTemplateService service;

    @PostMapping
    @Operation(summary = "Create a template", description = "Permission: NOTIFICATION_TEMPLATE_MANAGE. 409 when the code exists.")
    @PreAuthorize("hasAuthority('NOTIFICATION_TEMPLATE_MANAGE')")
    public ResponseEntity<NotificationTemplateResponse> create(@Valid @RequestBody CreateNotificationTemplateRequest request) {
        NotificationTemplateResponse created = service.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{code}").buildAndExpand(created.code()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    @Operation(summary = "List templates", description = "Permission: NOTIFICATION_VIEW. Sorted by code; page size is capped at 100.")
    @PreAuthorize("hasAuthority('NOTIFICATION_VIEW')")
    public PageResponse<NotificationTemplateResponse> list(@ParameterObject Pageable pageable) {
        return service.list(SafePageable.restrict(pageable, SORTABLE, DEFAULT_SORT));
    }

    @GetMapping("/{code}")
    @Operation(summary = "Get a template", description = "Permission: NOTIFICATION_VIEW.")
    @PreAuthorize("hasAuthority('NOTIFICATION_VIEW')")
    public NotificationTemplateResponse get(@PathVariable @NotBlank @Size(max = 120) @Pattern(regexp = CODE_PATTERN) String code) {
        return service.get(code);
    }

    @GetMapping("/{code}/history")
    @Operation(summary = "Template change history", description = "Permission: NOTIFICATION_TEMPLATE_MANAGE. Newest first, full content per version.")
    @PreAuthorize("hasAuthority('NOTIFICATION_TEMPLATE_MANAGE')")
    public java.util.List<TemplateHistory.Entry> history(
            @PathVariable @NotBlank @Size(max = 120) @Pattern(regexp = CODE_PATTERN) String code) {
        return service.history(code);
    }

    @PutMapping("/{code}")
    @Operation(summary = "Update a template",
            description = "Permission: NOTIFICATION_TEMPLATE_MANAGE. Send the 'version' you read; 409 if it changed meanwhile.")
    @PreAuthorize("hasAuthority('NOTIFICATION_TEMPLATE_MANAGE')")
    public NotificationTemplateResponse update(
            @PathVariable @NotBlank @Size(max = 120) @Pattern(regexp = CODE_PATTERN) String code,
            @Valid @RequestBody UpdateNotificationTemplateRequest request) {
        return service.update(code, request);
    }
}
