package org.bank.notification.service.implementation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bank.common.dto.enums.NotificationChannel;
import org.bank.common.dto.request.SendNotificationRequest;
import org.bank.common.dto.response.NotificationAttemptResponse;
import org.bank.common.dto.response.NotificationResponse;
import org.bank.common.dto.response.NotificationSummaryResponse;
import org.bank.common.dto.response.PageResponse;
import org.bank.common.exception.BusinessRuleException;
import org.bank.common.exception.ResourceNotFoundException;
import org.bank.common.security.correlation.CorrelationIds;
import org.bank.common.security.principal.CurrentUser;
import org.bank.notification.config.NotificationProperties;
import org.bank.notification.delivery.ChannelSenders;
import org.bank.notification.mapper.NotificationMapper;
import org.bank.notification.mapper.PageResponses;
import org.bank.notification.model.Notification;
import org.bank.notification.model.NotificationTemplate;
import org.bank.notification.repository.NotificationAttemptRepository;
import org.bank.notification.repository.NotificationRepository;
import org.bank.notification.repository.NotificationSearchCriteria;
import org.bank.notification.repository.NotificationSpecifications;
import org.bank.notification.repository.NotificationTemplateRepository;
import org.bank.notification.service.NotificationBranchScope;
import org.bank.notification.service.NotificationService;
import org.bank.notification.service.RecipientPolicy;
import org.bank.notification.service.TemplateRenderer;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationServiceImpl implements NotificationService {

    private final NotificationRepository notifications;
    private final NotificationAttemptRepository attempts;
    private final NotificationTemplateRepository templates;
    private final NotificationMapper mapper;
    private final TemplateRenderer renderer;
    private final RecipientPolicy recipientPolicy;
    private final ChannelSenders senders;
    private final NotificationProperties properties;
    private final NotificationBranchScope branchScope;
    private final Clock clock;

    @Override
    @Transactional
    public SendResult send(SendNotificationRequest request) {
        return queue(request, CurrentUser.require().userId());
    }

    @Override
    @Transactional
    public SendResult sendAsSystem(SendNotificationRequest request) {
        return queue(request, null);
    }

    private SendResult queue(SendNotificationRequest request, UUID createdBy) {
        NotificationChannel channel = request.channel() == null ? NotificationChannel.EMAIL : request.channel();
        if (!senders.supports(channel)) {
            throw new BusinessRuleException("Channel " + channel + " is not supported yet");
        }
        String externalId = blankToNull(request.externalId());
        if (externalId != null) {
            notifications.lockExternalId(externalId);
            var existing = notifications.findByExternalId(externalId);
            if (existing.isPresent()) {
                return new SendResult(mapper.toResponse(existing.get()), false);
            }
        }

        String recipient = recipientPolicy.normalise(channel, request.recipient());
        Content content = contentOf(request, channel);
        String correlationId = CorrelationIds.current() != null ? CorrelationIds.current() : UUID.randomUUID().toString();

        Notification saved = notifications.save(Notification.queue(externalId, content.templateCode(), channel,
                recipient, content.subject(), content.body(), content.sensitive(), properties.maxAttempts(),
                correlationId, createdBy, OffsetDateTime.now(clock), normaliseBranch(request.branchCode())));
        log.info("Notification {} queued: channel={} template={}", saved.getId(), channel, saved.getTemplateCode());
        return new SendResult(mapper.toResponse(saved), true);
    }

    @Override
    public NotificationResponse get(UUID id) {
        return mapper.toResponse(find(id));
    }

    @Override
    public PageResponse<NotificationSummaryResponse> search(NotificationSearchCriteria criteria, Pageable pageable) {
        return PageResponses.from(notifications.findAll(
                        NotificationSpecifications.matching(criteria, branchScope.restrictedBranch()), pageable),
                mapper::toSummary);
    }

    @Override
    public List<NotificationAttemptResponse> attempts(UUID id) {
        find(id);
        return attempts.findByNotificationIdOrderByAttemptAtAsc(id).stream().map(mapper::toAttemptResponse).toList();
    }

    @Override
    @Transactional
    public NotificationResponse retry(UUID id) {
        Notification notification = find(id);
        notification.retry(OffsetDateTime.now(clock), CurrentUser.require().userId());
        log.info("Notification {} re-queued by {}", id, CurrentUser.require().userId());
        return mapper.toResponse(notification);
    }

    @Override
    @Transactional
    public NotificationResponse cancel(UUID id) {
        Notification notification = find(id);
        notification.cancel(OffsetDateTime.now(clock), CurrentUser.require().userId());
        log.info("Notification {} cancelled by {}", id, CurrentUser.require().userId());
        return mapper.toResponse(notification);
    }

    private Notification find(UUID id) {
        Notification notification = notifications.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Notification", id));
        branchScope.require(notification);
        return notification;
    }

    private static String normaliseBranch(String branch) {
        return branch == null || branch.isBlank() ? null : branch.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private Content contentOf(SendNotificationRequest request, NotificationChannel channel) {
        String templateCode = blankToNull(request.templateCode());
        if (templateCode != null) {
            NotificationTemplate template = templates.findByCode(templateCode)
                    .orElseThrow(() -> new ResourceNotFoundException("Notification template", templateCode));
            if (template.getChannel() != channel) {
                throw new BusinessRuleException("Template " + templateCode + " is for the " + template.getChannel()
                        + " channel");
            }
            return new Content(templateCode,
                    renderer.renderSingleLine(template.getSubjectTemplate(), request.params()),
                    renderer.render(template.getBodyTemplate(), request.params()),
                    template.isSensitive());
        }
        String body = blankToNull(request.body());
        String subject = request.subject() == null ? null : request.subject().replaceAll("\\s+", " ").trim();
        if (body == null) {
            throw new BusinessRuleException("Either templateCode or body is required");
        }
        if (channel == NotificationChannel.EMAIL && (subject == null || subject.isEmpty())) {
            throw new BusinessRuleException("An email needs a subject");
        }
        return new Content(null, subject, body, false);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private record Content(String templateCode, String subject, String body, boolean sensitive) {
    }
}
