package org.bank.notification.service.implementation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bank.common.dto.enums.NotificationChannel;
import org.bank.common.dto.request.CreateNotificationTemplateRequest;
import org.bank.common.dto.request.UpdateNotificationTemplateRequest;
import org.bank.common.dto.response.NotificationTemplateResponse;
import org.bank.common.dto.response.PageResponse;
import org.bank.common.exception.DuplicateResourceException;
import org.bank.common.exception.ResourceNotFoundException;
import org.bank.common.security.principal.CurrentUser;
import org.bank.notification.mapper.NotificationMapper;
import org.bank.notification.mapper.PageResponses;
import org.bank.notification.model.NotificationTemplate;
import org.bank.notification.repository.NotificationTemplateRepository;
import org.bank.notification.service.NotificationTemplateService;
import org.bank.notification.service.TemplateHistory;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationTemplateServiceImpl implements NotificationTemplateService {

    private final NotificationTemplateRepository templates;
    private final NotificationMapper mapper;
    private final Clock clock;
    private final TemplateHistory history;

    @Override
    public List<TemplateHistory.Entry> history(String code) {
        find(code);
        return history.list(code);
    }

    @Override
    @Transactional
    public NotificationTemplateResponse create(CreateNotificationTemplateRequest request) {
        if (templates.existsByCode(request.code())) {
            throw new DuplicateResourceException("Notification template already exists: " + request.code());
        }
        NotificationChannel channel = request.channel() == null ? NotificationChannel.EMAIL : request.channel();
        NotificationTemplate saved = templates.save(NotificationTemplate.create(request.code(), channel,
                request.subjectTemplate(), request.bodyTemplate(), request.description(), Boolean.TRUE.equals(request.sensitive()),
                CurrentUser.require().userId(), OffsetDateTime.now(clock)));
        log.info("Notification template {} created by {}", saved.getCode(), saved.getCreatedBy());
        history.record(saved, saved.getCreatedBy(), OffsetDateTime.now(clock));
        return mapper.toTemplateResponse(saved);
    }

    @Override
    @Transactional
    public NotificationTemplateResponse update(String code, UpdateNotificationTemplateRequest request) {
        NotificationTemplate template = find(code);
        if (request.version() != null && request.version() != template.getVersion()) {
            throw new DuplicateResourceException("The template was changed by someone else; reload it and try again");
        }
        template.update(request.subjectTemplate(), request.bodyTemplate(), request.description(), Boolean.TRUE.equals(request.sensitive()),
                CurrentUser.require().userId(), OffsetDateTime.now(clock));
        // Flush so the new @Version is visible in the response.
        templates.flush();
        log.info("Notification template {} updated by {}", code, template.getUpdatedBy());
        history.record(template, template.getUpdatedBy(), OffsetDateTime.now(clock));
        return mapper.toTemplateResponse(template);
    }

    @Override
    public NotificationTemplateResponse get(String code) {
        return mapper.toTemplateResponse(find(code));
    }

    @Override
    public PageResponse<NotificationTemplateResponse> list(Pageable pageable) {
        return PageResponses.from(templates.findAll(pageable), mapper::toTemplateResponse);
    }

    private NotificationTemplate find(String code) {
        return templates.findByCode(code).orElseThrow(() -> new ResourceNotFoundException("Notification template", code));
    }
}
