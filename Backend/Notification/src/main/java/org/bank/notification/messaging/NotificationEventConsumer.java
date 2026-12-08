package org.bank.notification.messaging;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.bank.common.messaging.EventLogContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Subscribes to the topics that produce notifications; failures are retried, then parked on {@code <topic>.DLT}. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "bank.notification.events", name = "enabled", havingValue = "true")
public class NotificationEventConsumer {

    private final NotificationEventIngestor ingestor;

    @KafkaListener(topics = "#{'${bank.notification.events.topics}'.split(',')}",
            groupId = "${bank.notification.events.group-id:notification-service}")
    public void onEvent(ConsumerRecord<String, String> record) {
        EventLogContext.run(record, () -> ingestor.ingest(record.value()));
    }
}
