-- V4: anchors for the hash chain (AU3), and a branch on each record (AU7).
--  * audit_checkpoints: a periodic, HMAC-signed copy of the chain head (record id + hash). Rewriting the chain, or
--    deleting its newest records, no longer verifies against a checkpoint, and without the signing key (kept outside
--    the database) the checkpoints cannot be forged. The checkpoint is also written to the log stream as an
--    external anchor. Append-only like audit_logs.
--  * branch_code: copied from the event payload when it names a branch. Not part of the record hash (existing
--    records stay valid); the table is append-only, so the value cannot be changed after the fact.

create table audit_checkpoints (
    id bigint generated always as identity primary key,
    last_log_id bigint not null,
    head_hash char(64) not null,
    signature char(64) not null,
    created_at timestamptz not null
);
create index audit_checkpoints_last_log_idx on audit_checkpoints (last_log_id desc);

create trigger audit_checkpoints_append_only
    before update or delete on audit_checkpoints
    for each row execute function audit_reject_modification();
create trigger audit_checkpoints_no_truncate
    before truncate on audit_checkpoints
    for each statement execute function audit_reject_modification();

-- audit_logs rejects UPDATE; adding a nullable column is DDL and is not blocked by the row triggers.
alter table audit_logs add column branch_code varchar(20);
create index audit_logs_branch_created_at_idx on audit_logs (branch_code, created_at desc, id desc);
