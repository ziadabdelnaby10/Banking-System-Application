package org.bank.account.messaging;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.bank.account.service.AccountStatusWorkflow;
import org.bank.common.dto.dto.ApprovalDecision;
import org.bank.common.messaging.EventEnvelope;
import org.bank.common.messaging.EventLogContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Applies the decisions of the Approval service to pending status requests. Failures are retried, then parked on
 * {@code bank.approval.v1.DLT} (see {@code AccountKafkaConfiguration}); redelivered decisions are harmless because only
 * a PENDING request is acted on.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "bank.account.approval", name = "enabled", havingValue = "true")
public class ApprovalDecisionConsumer {

    private final AccountStatusWorkflow workflow;
    private final JsonMapper jsonMapper;

    @KafkaListener(topics = "${bank.account.approval.topic:bank.approval.v1}",
            groupId = "${bank.account.consumer.group-id:account-service}")
    public void onEvent(ConsumerRecord<String, String> record) {
        EventLogContext.run(record, () -> handle(record));
    }

    private void handle(ConsumerRecord<String, String> record) {
        EventEnvelope event = jsonMapper.readValue(record.value(), EventEnvelope.class);
        if (event.payload() == null || !event.eventType().startsWith("approval.")) {
            return;
        }
        workflow.onDecision(event.eventType(), jsonMapper.treeToValue(event.payload(), ApprovalDecision.class));
    }
}
