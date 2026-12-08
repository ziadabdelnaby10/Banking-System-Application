-- Stored responses for the shared Idempotency-Key filter (CommonSecurity). One row per (caller, key).
create table idempotency_records
(
    owner             varchar(100) not null,
    key_value         varchar(128) not null,
    request_hash      char(64)     not null,
    status            varchar(12)  not null,
    response_status   integer,
    response_headers  text,
    content_type      varchar(100),
    response_body     text,
    created_at        timestamptz  not null default now(),
    expires_at        timestamptz  not null,
    constraint idempotency_records_pk primary key (owner, key_value),
    constraint idempotency_records_status_chk check (status in ('IN_PROGRESS', 'COMPLETED'))
);

create index idempotency_records_expires_at_idx on idempotency_records (expires_at);
