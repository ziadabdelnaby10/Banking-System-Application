-- V4: tasks nobody decided are closed as EXPIRED by a scheduled job (AP3). No expires_at column: the age limit is
-- configuration (bank.approval.expiry.after), so changing it applies to tasks already waiting.

alter table approvals drop constraint approvals_status_chk;
alter table approvals add constraint approvals_status_chk
    check (status in ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED', 'EXPIRED'));

alter table approvals drop constraint approvals_decision_chk;
alter table approvals add constraint approvals_decision_chk check (
    (status = 'PENDING' and decided_at is null and checker_id is null)
    or (status in ('APPROVED', 'REJECTED') and decided_at is not null and checker_id is not null)
    or (status in ('CANCELLED', 'EXPIRED') and decided_at is not null)
);
