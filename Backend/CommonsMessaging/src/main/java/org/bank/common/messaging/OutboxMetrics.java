package org.bank.common.messaging;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Outbox backlog gauges, read on each scrape from the partial index of unpublished rows:
 * {@code bank.outbox.pending} (rows waiting) and {@code bank.outbox.oldest.age} (seconds the oldest has waited).
 * A growing age means the relay or the broker is stuck. The value is NaN when the database cannot be read.
 */
public class OutboxMetrics {

    static final String PENDING = "bank.outbox.pending";
    static final String OLDEST_AGE = "bank.outbox.oldest.age";

    private final JdbcTemplate jdbc;

    public OutboxMetrics(JdbcTemplate jdbc, MeterRegistry registry) {
        this.jdbc = jdbc;
        Gauge.builder(PENDING, this, OutboxMetrics::pending)
                .description("Outbox rows not yet published to Kafka").register(registry);
        Gauge.builder(OLDEST_AGE, this, OutboxMetrics::oldestAgeSeconds)
                .baseUnit("seconds").description("Age of the oldest unpublished outbox row").register(registry);
    }

    double pending() {
        try {
            Long count = jdbc.queryForObject("select count(*) from outbox_events where published_at is null", Long.class);
            return count == null ? 0 : count;
        } catch (DataAccessException e) {
            return Double.NaN;
        }
    }

    double oldestAgeSeconds() {
        try {
            Double age = jdbc.queryForObject("select coalesce(extract(epoch from now() - min(created_at)), 0)::float8 "
                    + "from outbox_events where published_at is null", Double.class);
            return age == null ? 0 : age;
        } catch (DataAccessException e) {
            return Double.NaN;
        }
    }
}
