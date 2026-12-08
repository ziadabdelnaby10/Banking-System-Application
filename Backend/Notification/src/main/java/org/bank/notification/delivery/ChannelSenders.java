package org.bank.notification.delivery;

import org.bank.common.dto.enums.NotificationChannel;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Looks up the sender of a channel from the registered {@link NotificationChannelSender} beans. */
@Component
public class ChannelSenders {

    private final Map<NotificationChannel, NotificationChannelSender> byChannel = new EnumMap<>(NotificationChannel.class);

    public ChannelSenders(List<NotificationChannelSender> senders) {
        senders.forEach(sender -> byChannel.put(sender.channel(), sender));
    }

    public boolean supports(NotificationChannel channel) {
        return byChannel.containsKey(channel);
    }

    public Optional<NotificationChannelSender> find(NotificationChannel channel) {
        return Optional.ofNullable(byChannel.get(channel));
    }
}
