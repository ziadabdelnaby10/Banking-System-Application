package org.bank.notification.messaging;

import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.admin.NewTopic;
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
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.util.backoff.FixedBackOff;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Retry three times one second apart, then park the record on {@code <topic>.DLT}. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "bank.notification.events", name = "enabled", havingValue = "true")
class NotificationKafkaConfiguration {

    @Bean
    DefaultErrorHandler notificationKafkaErrorHandler(KafkaOperations<Object, Object> kafka, MeterRegistry meters) {
        DeadLetterPublishingRecoverer publisher = new DeadLetterPublishingRecoverer(kafka,
                (record, ex) -> new TopicPartition(record.topic() + ".DLT", -1));
        // A record on a DLT is an event that never became a notification: count it so an alert can fire.
        ConsumerRecordRecoverer recoverer = (record, ex) -> {
            meters.counter("bank.notification.events.dead_lettered", "topic", record.topic()).increment();
            publisher.accept(record, ex);
        };
        return new DefaultErrorHandler(recoverer, new FixedBackOff(1_000L, 3L));
    }

    /** Creates each subscribed topic and its dead-letter topic if missing, so start order does not matter. */
    @Bean
    KafkaAdmin.NewTopics notificationTopics(@Value("${bank.notification.events.topics}") String topics,
                                            @Value("${bank.notification.events.partitions:3}") int partitions,
                                            @Value("${bank.notification.events.replicas:3}") short replicas,
                                            @Value("${bank.notification.events.short-retention-topics:bank.identity.mfa.v1}") String shortRetention) {
        Set<String> secretTopics = Arrays.stream(shortRetention.split(",")).map(String::trim).collect(Collectors.toSet());
        return new KafkaAdmin.NewTopics(Arrays.stream(topics.split(","))
                .map(String::trim)
                .flatMap(topic -> Stream.of(topic, topic + ".DLT"))
                .map(name -> {
                    TopicBuilder builder = TopicBuilder.name(name).partitions(partitions).replicas(replicas);
                    // Topics that carry one-time codes (and their dead-letter copies) are kept for ten minutes only.
                    if (secretTopics.contains(name.replace(".DLT", ""))) {
                        builder.config("retention.ms", "600000");
                    }
                    return builder.build();
                })
                .toArray(NewTopic[]::new));
    }
}
