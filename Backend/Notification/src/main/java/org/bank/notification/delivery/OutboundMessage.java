package org.bank.notification.delivery;

import org.bank.common.dto.enums.NotificationChannel;

import java.util.UUID;

/** What a sender needs to deliver one message. */
public record OutboundMessage(UUID notificationId, NotificationChannel channel, String recipient, String subject,
                              String body) {
}
