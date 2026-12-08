package org.bank.common.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EventLogContextTest {

    @Test
    void handlerSeesTheHeaderIdAndTheMdcIsCleanedUp() {
        ConsumerRecord<String, String> record = new ConsumerRecord<>("t", 0, 0L, "k", "v");
        record.headers().add(EventEnvelope.HEADER_CORRELATION_ID, "corr-123".getBytes(StandardCharsets.UTF_8));
        AtomicReference<String> seen = new AtomicReference<>();

        EventLogContext.run(record, () -> seen.set(MDC.get(EventLogContext.MDC_KEY)));

        assertEquals("corr-123", seen.get(), () -> "handler should see the id from the record header");
        assertNull(MDC.get(EventLogContext.MDC_KEY), "MDC must be cleared afterwards");
    }

    @Test
    void recordWithoutHeaderLeavesMdcUntouched() {
        ConsumerRecord<String, String> record = new ConsumerRecord<>("t", 0, 0L, "k", "v");
        AtomicReference<String> seen = new AtomicReference<>("unset");

        EventLogContext.run(record, () -> seen.set(MDC.get(EventLogContext.MDC_KEY)));

        assertNull(seen.get());
    }
}
