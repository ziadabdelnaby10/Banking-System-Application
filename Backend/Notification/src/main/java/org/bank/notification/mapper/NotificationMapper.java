package org.bank.notification.mapper;

import org.bank.common.dto.response.NotificationAttemptResponse;
import org.bank.common.dto.response.NotificationResponse;
import org.bank.common.dto.response.NotificationSummaryResponse;
import org.bank.common.dto.response.NotificationTemplateResponse;
import org.bank.notification.model.Notification;
import org.bank.notification.model.NotificationAttempt;
import org.bank.notification.model.NotificationTemplate;
import org.bank.notification.service.RecipientMasker;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(config = MapStructConfig.class, uses = RecipientMasker.class)
public interface NotificationMapper {

    // Sensitive messages (one-time codes) never expose their content through the API.
    @Mapping(target = "recipient", source = "recipient", qualifiedByName = RecipientMasker.QUALIFIER)
    @Mapping(target = "body", expression = "java(notification.isSensitive() ? null : notification.getBody())")
    NotificationResponse toResponse(Notification notification);

    @Mapping(target = "recipient", source = "recipient", qualifiedByName = RecipientMasker.QUALIFIER)
    NotificationSummaryResponse toSummary(Notification notification);

    NotificationAttemptResponse toAttemptResponse(NotificationAttempt attempt);

    NotificationTemplateResponse toTemplateResponse(NotificationTemplate template);
}
