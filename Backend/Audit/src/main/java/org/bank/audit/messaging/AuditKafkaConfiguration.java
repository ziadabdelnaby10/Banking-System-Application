package org.bank.audit.messaging;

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

import java.util.Arrays;

/** Consumer-side wiring: retry three times one second apart, then park the record on {@code <topic>.DLT}. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "bank.audit.consumer", name = "enabled", havingValue = "true")
class AuditKafkaConfiguration {

    @Bean
    DefaultErrorHandler auditKafkaErrorHandler(KafkaOperations<Object, Object> kafka) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafka,
                (record, ex) -> new TopicPartition(record.topic() + ".DLT", -1));
        return new DefaultErrorHandler(recoverer, new FixedBackOff(1_000L, 3L));
    }

    /** Creates each subscribed topic and its dead-letter topic if missing, so start order does not matter. */
    @Bean
    KafkaAdmin.NewTopics auditTopics(@Value("${bank.audit.consumer.topics}") String topics,
                                     @Value("${bank.audit.consumer.partitions:3}") int partitions,
                                     @Value("${bank.audit.consumer.replicas:3}") short replicas) {
        return new KafkaAdmin.NewTopics(Arrays.stream(topics.split(","))
                .map(String::trim)
                .flatMap(topic -> java.util.stream.Stream.of(topic, topic + ".DLT"))
                .map(name -> TopicBuilder.name(name).partitions(partitions).replicas(replicas).build())
                .toArray(org.apache.kafka.clients.admin.NewTopic[]::new));
    }
}
