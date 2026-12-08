-- V1: Notification service schema (ADR-007).
-- Time-ordered UUIDv7 ids are assigned by the application. No foreign keys to tables owned by other services
-- (created_by is a plain uuid), so the service can be deployed and migrated on its own.

create table notification_templates
(
    id               uuid primary key,
    code             varchar(120)  not null,
    channel          varchar(20)   not null default 'EMAIL',
    subject_template varchar(512),
    body_template    text          not null,
    description      varchar(1000),
    -- A sensitive template (e.g. a one-time code) is never echoed by the API; its rendered body is erased once sent.
    sensitive        boolean       not null default false,
    version          bigint        not null default 0,
    created_at       timestamptz   not null default now(),
    updated_at       timestamptz   not null default now(),
    created_by       uuid,
    updated_by       uuid,
    constraint notification_templates_code_uk unique (code),
    constraint notification_templates_channel_ck check (channel in ('EMAIL', 'SMS', 'IN_APP'))
);

create table notifications
(
    id              uuid primary key,
    external_id     varchar(128),                              -- caller-supplied idempotency key
    template_code   varchar(120),                              -- snapshot of the template used (null for ad-hoc sends)
    channel         varchar(20)   not null default 'EMAIL',
    recipient       varchar(320)  not null,                    -- stored lower-case
    subject         varchar(512),
    body            text,                                      -- erased after delivery when sensitive
    sensitive       boolean       not null default false,
    status          varchar(20)   not null default 'PENDING',
    attempts        integer       not null default 0,
    max_attempts    integer       not null default 5,
    next_attempt_at timestamptz   not null default now(),      -- when the worker may try next (backoff)
    locked_until    timestamptz,                               -- lease taken by a worker while it delivers
    last_error      varchar(500),
    correlation_id  varchar(64)   not null,
    last_attempt_at timestamptz,
    sent_at         timestamptz,
    created_at      timestamptz   not null default now(),
    updated_at      timestamptz   not null default now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint        not null default 0,
    constraint notifications_status_ck check (status in ('PENDING', 'SENT', 'FAILED', 'CANCELLED')),
    constraint notifications_channel_ck check (channel in ('EMAIL', 'SMS', 'IN_APP')),
    constraint notifications_attempts_ck check (attempts >= 0 and max_attempts between 1 and 20)
);

-- Idempotency: one notification per external id.
create unique index notifications_external_uidx on notifications (external_id) where external_id is not null;
-- Delivery worker: only the (small) set of PENDING rows is indexed, ordered by when they are due.
create index notifications_due_idx on notifications (next_attempt_at) where status = 'PENDING';
-- Search screens: newest first, optionally by status or recipient (all keyset-friendly, no sort step).
create index notifications_created_idx on notifications (created_at desc, id desc);
create index notifications_status_created_idx on notifications (status, created_at desc, id desc);
create index notifications_recipient_created_idx on notifications (recipient, created_at desc);
create index notifications_correlation_idx on notifications (correlation_id);

create table notification_attempts
(
    id              uuid primary key,
    notification_id uuid         not null references notifications (id) on delete cascade,
    provider        varchar(120) not null,
    status          varchar(20)  not null,
    response_text   varchar(500),
    correlation_id  varchar(64)  not null,
    attempt_at      timestamptz  not null default now(),
    constraint notification_attempts_status_ck check (status in ('SUCCESS', 'FAILURE'))
);

create index notification_attempts_notification_idx on notification_attempts (notification_id, attempt_at);

-- Transactional outbox (ADR-006): written in the same transaction as the state change; a relay is a later step.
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
