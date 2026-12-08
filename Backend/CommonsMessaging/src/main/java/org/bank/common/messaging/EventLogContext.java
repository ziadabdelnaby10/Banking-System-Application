package org.bank.common.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;

/**
 * Puts the correlation id carried by a consumed event (record header {@value EventEnvelope#HEADER_CORRELATION_ID})
 * into the logging MDC for the duration of the handler, so the logs of a Kafka-driven flow show the id of the
 * request that started it. The MDC key matches {@code CorrelationIds.MDC_KEY} in CommonSecurity.
 */
public final class EventLogContext {

    public static final String MDC_KEY = "correlationId";

    private EventLogContext() {
    }

    public static void run(ConsumerRecord<?, ?> record, Runnable handler) {
        Header header = record.headers().lastHeader(EventEnvelope.HEADER_CORRELATION_ID);
        String previous = MDC.get(MDC_KEY);
        if (header != null && header.value() != null && header.value().length > 0) {
            MDC.put(MDC_KEY, new String(header.value(), StandardCharsets.UTF_8));
        }
        try {
            handler.run();
        } finally {
            if (previous == null) {
                MDC.remove(MDC_KEY);
            } else {
                MDC.put(MDC_KEY, previous);
            }
        }
    }
}
