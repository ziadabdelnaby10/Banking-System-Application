package org.bank.common.security.idempotency;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Deletes expired {@code idempotency_records} on a fixed delay. Uses its own daemon thread so a service does not
 * need {@code @EnableScheduling}; a failed run is logged and the next one still happens.
 */
public class IdempotencyPurger implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyPurger.class);

    private final IdempotencyStore store;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "idempotency-purger");
        thread.setDaemon(true);
        return thread;
    });

    public IdempotencyPurger(IdempotencyStore store, Duration interval) {
        this.store = store;
        long seconds = Math.max(1, interval.toSeconds());
        executor.scheduleWithFixedDelay(this::purge, seconds, seconds, TimeUnit.SECONDS);
    }

    /** @return how many expired records were deleted; 0 when the run failed */
    int purge() {
        try {
            int deleted = store.purgeExpired();
            if (deleted > 0) {
                log.info("Deleted {} expired idempotency records", deleted);
            }
            return deleted;
        } catch (RuntimeException e) {
            log.warn("Idempotency purge failed; will retry on the next run", e);
            return 0;
        }
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
