package org.bank.common.dto.enums;

/**
 * Lifecycle of a notification. PENDING is picked up by the delivery worker; SENT, FAILED (attempts exhausted)
 * and CANCELLED are final unless an operator retries a FAILED one.
 */
public enum NotificationStatus {
    PENDING,
    SENT,
    FAILED,
    CANCELLED
}
