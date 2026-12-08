package org.bank.common.messaging;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Enabled per service with {@code bank.outbox.relay.enabled=true}; needs {@code bank.outbox.relay.topic}. */
@AutoConfiguration(afterName = {
        "org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration"})
@EnableConfigurationProperties(OutboxRelayProperties.class)
@ConditionalOnProperty(prefix = "bank.outbox.relay", name = "enabled", havingValue = "true")
@EnableScheduling
public class OutboxRelayAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    OutboxRelay outboxRelay(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                            KafkaTemplate<String, String> kafka, JsonMapper jsonMapper,
                            OutboxRelayProperties properties) {
        if (properties.topic() == null || properties.topic().isBlank()) {
            throw new IllegalStateException("bank.outbox.relay.topic must be set when the outbox relay is enabled");
        }
        return new OutboxRelay(jdbc, new TransactionTemplate(transactionManager), kafka, jsonMapper, properties);
    }

    /** Backlog gauges; registered only when the service has a MeterRegistry (every service ships Actuator). */
    @Bean
    OutboxMetrics outboxMetrics(JdbcTemplate jdbc, ObjectProvider<MeterRegistry> registry) {
        MeterRegistry meters = registry.getIfAvailable();
        return meters == null ? null : new OutboxMetrics(jdbc, meters);
    }
}
