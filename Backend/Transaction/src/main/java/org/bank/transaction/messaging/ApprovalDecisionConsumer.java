package org.bank.transaction.messaging;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.bank.common.dto.dto.ApprovalDecision;
import org.bank.common.messaging.EventEnvelope;
import org.bank.common.messaging.EventLogContext;
import org.bank.transaction.service.TransactionApprovalFlow;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Applies the decisions of the Approval service to waiting transactions. Failures are retried, then parked on
 * {@code bank.approval.v1.DLT} (see {@code ApprovalKafkaConfiguration}); redelivered decisions are harmless.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "bank.transaction.approval", name = "enabled", havingValue = "true")
public class ApprovalDecisionConsumer {

    private final TransactionApprovalFlow flow;
    private final JsonMapper jsonMapper;

    @KafkaListener(topics = "${bank.transaction.approval.topic:bank.approval.v1}",
            groupId = "${bank.transaction.approval.group-id:transaction-service}")
    public void onEvent(ConsumerRecord<String, String> record) {
        EventLogContext.run(record, () -> handle(record));
    }

    private void handle(ConsumerRecord<String, String> record) {
        EventEnvelope event = jsonMapper.readValue(record.value(), EventEnvelope.class);
        if (event.payload() == null || !event.eventType().startsWith("approval.")) {
            return;
        }
        flow.onDecision(event.eventType(), jsonMapper.treeToValue(event.payload(), ApprovalDecision.class));
    }
}
