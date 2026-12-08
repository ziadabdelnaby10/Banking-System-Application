package org.bank.notification.event;

import java.util.UUID;

/** Outbox event names and payloads. Payloads carry ids and counts only: no recipient, no message content. */
public final class NotificationEvents {

    public static final String AGGREGATE = "Notification";

    public static final String SENT = "notification.sent";
    public static final String FAILED = "notification.failed";

    private NotificationEvents() {
    }

    public record Delivery(UUID notificationId, String channel, String templateCode, int attempts) {
    }
}
