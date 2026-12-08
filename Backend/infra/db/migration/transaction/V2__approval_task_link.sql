-- V2: link a PENDING_APPROVAL transaction to its task in the Approval service (ADR-005).
-- Null for transactions decided locally (approval integration off) and for ones that never needed a checker.
alter table transactions add column approval_task_id uuid;

create unique index transactions_approval_task_uk on transactions (approval_task_id) where approval_task_id is not null;
