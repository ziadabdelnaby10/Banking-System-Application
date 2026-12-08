package org.bank.common.dto.enums;

/** Delivery channel of a notification. Only EMAIL has a sender today; the others are reserved (ADR-007). */
public enum NotificationChannel {
    EMAIL,
    SMS,
    IN_APP
}
