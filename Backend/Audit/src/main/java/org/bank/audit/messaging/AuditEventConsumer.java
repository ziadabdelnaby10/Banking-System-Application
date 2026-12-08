package org.bank.audit.messaging;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.bank.common.messaging.EventLogContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Subscribes to the domain-event topics (docs/contracts.md, "Events"). A message that cannot be processed is retried
 * and then sent to {@code <topic>.DLT} by the error handler in {@link AuditKafkaConfiguration}.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "bank.audit.consumer", name = "enabled", havingValue = "true")
public class AuditEventConsumer {

    private final AuditEventIngestor ingestor;

    @KafkaListener(topics = "#{'${bank.audit.consumer.topics}'.split(',')}", groupId = "${bank.audit.consumer.group-id:audit-service}")
    public void onEvent(ConsumerRecord<String, String> record) {
        EventLogContext.run(record, () -> ingestor.ingest(record.topic(), record.value()));
    }
}
