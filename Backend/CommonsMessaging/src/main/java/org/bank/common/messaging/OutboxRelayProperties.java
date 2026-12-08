package org.bank.common.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

import java.time.Duration;
import java.util.Map;
import java.util.Set;

/**
 * Relay settings. {@code topic} is the default topic the owning service publishes to (e.g. {@code bank.account.v1});
 * records are keyed by aggregate id so events of one aggregate stay ordered.
 * <ul>
 *   <li>{@code topics}: aggregate type to topic, for aggregates that must not share the default topic.</li>
 *   <li>{@code ephemeralAggregates}: aggregate types whose payload is replaced by {@code {}} as soon as the broker
 *       acknowledges the event, so one-time secrets do not stay in the outbox table.</li>
 * </ul>
 */
@ConfigurationProperties("bank.outbox.relay")
public record OutboxRelayProperties(
        boolean enabled,
        String topic,
        Integer batchSize,
        Duration pollInterval,
        Duration sendTimeout,
        Map<String, String> topics,
        Set<String> ephemeralAggregates) {

    @ConstructorBinding
    public OutboxRelayProperties {
        batchSize = batchSize == null ? 50 : batchSize;
        pollInterval = pollInterval == null ? Duration.ofSeconds(1) : pollInterval;
        sendTimeout = sendTimeout == null ? Duration.ofSeconds(10) : sendTimeout;
        topics = topics == null ? Map.of() : Map.copyOf(topics);
        ephemeralAggregates = ephemeralAggregates == null ? Set.of() : Set.copyOf(ephemeralAggregates);
    }

    public OutboxRelayProperties(boolean enabled, String topic, Integer batchSize, Duration pollInterval,
                                 Duration sendTimeout) {
        this(enabled, topic, batchSize, pollInterval, sendTimeout, null, null);
    }

    public String topicFor(String aggregateType) {
        return topics.getOrDefault(aggregateType, topic);
    }
}
