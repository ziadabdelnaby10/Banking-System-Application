create table outbox_events
(
    id             uuid primary key,
    aggregate_type varchar(50)  not null,
    aggregate_id   uuid         not null,
    event_type     varchar(100) not null,
    payload        jsonb        not null,
    correlation_id varchar(64),
    created_at     timestamptz  not null default now(),
    published_at   timestamptz
);

create index outbox_events_unpublished_idx on outbox_events (created_at) where published_at is null;
