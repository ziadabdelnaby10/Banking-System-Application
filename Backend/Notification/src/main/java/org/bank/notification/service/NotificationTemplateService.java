package org.bank.notification.service;

import org.bank.common.dto.request.CreateNotificationTemplateRequest;
import org.bank.common.dto.request.UpdateNotificationTemplateRequest;
import org.bank.common.dto.response.NotificationTemplateResponse;
import org.bank.common.dto.response.PageResponse;
import org.springframework.data.domain.Pageable;

public interface NotificationTemplateService {

    NotificationTemplateResponse create(CreateNotificationTemplateRequest request);

    NotificationTemplateResponse update(String code, UpdateNotificationTemplateRequest request);

    NotificationTemplateResponse get(String code);

    java.util.List<TemplateHistory.Entry> history(String code);

    PageResponse<NotificationTemplateResponse> list(Pageable pageable);
}
