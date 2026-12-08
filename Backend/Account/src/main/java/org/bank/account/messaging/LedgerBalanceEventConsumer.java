package org.bank.account.messaging;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.bank.common.messaging.EventLogContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Subscribes to the Ledger topic; failures are retried, then parked on {@code <topic>.DLT}. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "bank.account.consumer", name = "enabled", havingValue = "true")
public class LedgerBalanceEventConsumer {

    private final LedgerBalanceEventIngestor ingestor;

    @KafkaListener(topics = "${bank.account.consumer.topic:bank.ledger.v1}",
            groupId = "${bank.account.consumer.group-id:account-service}")
    public void onEvent(ConsumerRecord<String, String> record) {
        EventLogContext.run(record, () -> ingestor.ingest(record.value()));
    }
}
