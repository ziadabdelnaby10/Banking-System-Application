-- Ingestion de-duplication for Kafka events (docs/contracts.md, "Events").
-- The event id is the outbox row id of the publishing service and is stable across redeliveries, so recording it in
-- the same transaction as the audit record makes at-least-once delivery effectively exactly-once for the trail.
CREATE TABLE consumed_events (
    event_id    UUID         PRIMARY KEY,
    topic       VARCHAR(120) NOT NULL,
    consumed_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
