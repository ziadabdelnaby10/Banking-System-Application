package org.bank.notification.repository;

import org.bank.notification.model.NotificationAttempt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface NotificationAttemptRepository extends JpaRepository<NotificationAttempt, UUID> {

    List<NotificationAttempt> findByNotificationIdOrderByAttemptAtAsc(UUID notificationId);
}
