package org.bank.notification.delivery;

import org.bank.common.dto.enums.NotificationChannel;

/**
 * Port for one delivery channel (Open/Closed: a new channel or provider is a new implementation, the worker does
 * not change). Implementations must throw {@link DeliveryException} on failure.
 */
public interface NotificationChannelSender {

    NotificationChannel channel();

    /** Provider name recorded with every attempt (e.g. "smtp"). */
    String provider();

    void send(OutboundMessage message);
}
