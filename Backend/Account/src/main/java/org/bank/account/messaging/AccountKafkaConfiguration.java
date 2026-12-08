package org.bank.account.messaging;

import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/** Retry three times one second apart, then park the record on {@code <topic>.DLT}. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "bank.account.consumer", name = "enabled", havingValue = "true")
class AccountKafkaConfiguration {

    @Bean
    DefaultErrorHandler accountKafkaErrorHandler(KafkaOperations<Object, Object> kafka) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafka,
                (record, ex) -> new TopicPartition(record.topic() + ".DLT", -1));
        return new DefaultErrorHandler(recoverer, new FixedBackOff(1_000L, 3L));
    }

    /** Creates the Ledger topic and its dead-letter topic if missing, so start order does not matter. */
    @Bean
    KafkaAdmin.NewTopics accountTopics(@Value("${bank.account.consumer.topic:bank.ledger.v1}") String topic,
                                       @Value("${bank.account.consumer.partitions:3}") int partitions,
                                       @Value("${bank.account.consumer.replicas:3}") short replicas) {
        return new KafkaAdmin.NewTopics(
                TopicBuilder.name(topic).partitions(partitions).replicas(replicas).build(),
                TopicBuilder.name(topic + ".DLT").partitions(partitions).replicas(replicas).build());
    }

    /** The Approval topic and its dead-letter topic, only when the approval flow is on. */
    @Bean
    @ConditionalOnProperty(prefix = "bank.account.approval", name = "enabled", havingValue = "true")
    KafkaAdmin.NewTopics approvalTopics(@Value("${bank.account.approval.topic:bank.approval.v1}") String topic,
                                        @Value("${bank.account.consumer.partitions:3}") int partitions,
                                        @Value("${bank.account.consumer.replicas:3}") short replicas) {
        return new KafkaAdmin.NewTopics(
                TopicBuilder.name(topic).partitions(partitions).replicas(replicas).build(),
                TopicBuilder.name(topic + ".DLT").partitions(partitions).replicas(replicas).build());
    }
}
