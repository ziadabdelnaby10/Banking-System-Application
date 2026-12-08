-- V2: tamper evidence and performance for the audit trail.
--  * hash chain: every audit_logs row stores the hash of its content plus the hash of the previous row, so a
--    modified, removed or re-ordered record is detected by GET /api/v1/audit/verify
--  * both tables are append-only: UPDATE, DELETE and TRUNCATE are rejected by triggers
--  * ip_address becomes plain text (the service validates the format) so it maps without a custom type

alter table audit_logs add column if not exists prev_hash char(64);
alter table audit_logs add column if not exists record_hash char(64);
alter table audit_logs alter column ip_address type varchar(45) using host(ip_address);

-- Newest-first listing and range scans (the default sort of the search endpoint).
create index if not exists audit_logs_created_at_idx on audit_logs (created_at desc, id desc);
create index if not exists audit_logs_source_created_at_idx on audit_logs (source_service, created_at desc);
create index if not exists audit_logs_action_created_at_idx on audit_logs (action, created_at desc);
-- Append-only table: a BRIN index is tiny and enough for time-range scans over very large volumes.
create index if not exists audit_logs_created_at_brin_idx on audit_logs using brin (created_at);

create or replace function audit_reject_modification() returns trigger as
$$
begin
    raise exception '% is append-only: % is not allowed', tg_table_name, tg_op
        using errcode = 'restrict_violation';
end;
$$ language plpgsql;

drop trigger if exists audit_logs_append_only on audit_logs;
create trigger audit_logs_append_only
    before update or delete on audit_logs
    for each row execute function audit_reject_modification();

drop trigger if exists audit_logs_no_truncate on audit_logs;
create trigger audit_logs_no_truncate
    before truncate on audit_logs
    for each statement execute function audit_reject_modification();

drop trigger if exists event_store_append_only on event_store;
create trigger event_store_append_only
    before update or delete on event_store
    for each row execute function audit_reject_modification();

drop trigger if exists event_store_no_truncate on event_store;
create trigger event_store_no_truncate
    before truncate on event_store
    for each statement execute function audit_reject_modification();
