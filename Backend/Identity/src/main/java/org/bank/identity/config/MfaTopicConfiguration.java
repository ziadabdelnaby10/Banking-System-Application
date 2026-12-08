package org.bank.identity.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Creates the MFA topic with a short retention so a one-time code does not stay on the broker. Only when the outbox
 * relay runs (otherwise tests and local runs without Kafka would wait for a broker).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "bank.outbox.relay", name = "enabled", havingValue = "true")
public class MfaTopicConfiguration {

    private static final String TEN_MINUTES_MS = "600000";

    @Bean
    NewTopic mfaTopic() {
        return TopicBuilder.name("bank.identity.mfa.v1")
                .config("retention.ms", TEN_MINUTES_MS)
                .build();
    }
}
