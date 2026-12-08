package org.bank.notification.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.bank.common.dto.request.SendNotificationRequest;
import org.bank.common.dto.response.NotificationAttemptResponse;
import org.bank.common.dto.response.NotificationResponse;
import org.bank.common.dto.response.NotificationSummaryResponse;
import org.bank.common.dto.response.PageResponse;
import org.bank.notification.config.OpenApiConfig;
import org.bank.notification.repository.NotificationSearchCriteria;
import org.bank.notification.service.NotificationService;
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
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications", description = "Queue messages for asynchronous delivery and follow their state. Requires a "
        + "bearer token; the permission needed is listed per operation. Delivery is done by a background worker with "
        + "retries, so a successful call means 'queued', not 'delivered'.")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class NotificationController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "status", "channel");
    // Matches notifications_created_idx (newest first, no sort step).
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final NotificationService service;

    @PostMapping
    @Operation(summary = "Queue a notification",
            description = "Permission: NOTIFICATION_SEND. Give a templateCode with params, or a subject and body. "
                    + "Repeating a request with the same externalId returns the first notification (200 instead of 201). "
                    + "Only the EMAIL channel is available today.")
    @PreAuthorize("hasAuthority('NOTIFICATION_SEND')")
    public ResponseEntity<NotificationResponse> send(@Valid @RequestBody SendNotificationRequest request) {
        NotificationService.SendResult result = service.send(request);
        if (!result.created()) {
            return ResponseEntity.ok(result.notification());
        }
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(result.notification().id()).toUri();
        return ResponseEntity.created(location).body(result.notification());
    }

    @GetMapping
    @Operation(summary = "Search notifications",
            description = "Permission: NOTIFICATION_VIEW. Newest first; page size is capped at 100. Sortable fields: "
                    + "createdAt, status, channel. 'from' is inclusive and 'to' exclusive. Recipients are masked.")
    @PreAuthorize("hasAuthority('NOTIFICATION_VIEW')")
    public PageResponse<NotificationSummaryResponse> search(@ParameterObject @Valid NotificationSearchCriteria criteria,
                                                            @ParameterObject Pageable pageable) {
        return service.search(criteria, SafePageable.restrict(pageable, SORTABLE, DEFAULT_SORT));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a notification",
            description = "Permission: NOTIFICATION_VIEW. The body is omitted for sensitive messages such as one-time codes.")
    @PreAuthorize("hasAuthority('NOTIFICATION_VIEW')")
    public NotificationResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @GetMapping("/{id}/attempts")
    @Operation(summary = "Delivery attempts of a notification", description = "Permission: NOTIFICATION_VIEW. Oldest first.")
    @PreAuthorize("hasAuthority('NOTIFICATION_VIEW')")
    public List<NotificationAttemptResponse> attempts(@PathVariable UUID id) {
        return service.attempts(id);
    }

    @PostMapping("/{id}/retry")
    @Operation(summary = "Retry a failed notification",
            description = "Permission: NOTIFICATION_RETRY. Only FAILED notifications; they get a fresh set of attempts.")
    @PreAuthorize("hasAuthority('NOTIFICATION_RETRY')")
    public NotificationResponse retry(@PathVariable UUID id) {
        return service.retry(id);
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel a pending notification",
            description = "Permission: NOTIFICATION_RETRY. Only PENDING notifications.")
    @PreAuthorize("hasAuthority('NOTIFICATION_RETRY')")
    public NotificationResponse cancel(@PathVariable UUID id) {
        return service.cancel(id);
    }
}
