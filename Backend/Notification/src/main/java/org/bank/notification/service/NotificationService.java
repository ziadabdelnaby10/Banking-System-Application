package org.bank.notification.service;

import org.bank.common.dto.request.SendNotificationRequest;
import org.bank.common.dto.response.NotificationAttemptResponse;
import org.bank.common.dto.response.NotificationResponse;
import org.bank.common.dto.response.NotificationSummaryResponse;
import org.bank.common.dto.response.PageResponse;
import org.bank.notification.repository.NotificationSearchCriteria;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

public interface NotificationService {

    /** Queues a notification. {@code created} is false when the request repeated an earlier {@code externalId}. */
    SendResult send(SendNotificationRequest request);

    /** Same as {@link #send}, for work started by a platform event: no signed-in user, {@code created_by} stays empty. */
    SendResult sendAsSystem(SendNotificationRequest request);

    NotificationResponse get(UUID id);

    PageResponse<NotificationSummaryResponse> search(NotificationSearchCriteria criteria, Pageable pageable);

    List<NotificationAttemptResponse> attempts(UUID id);

    /** FAILED -> PENDING with a fresh set of attempts. */
    NotificationResponse retry(UUID id);

    /** PENDING -> CANCELLED. */
    NotificationResponse cancel(UUID id);

    record SendResult(NotificationResponse notification, boolean created) {
    }
}
