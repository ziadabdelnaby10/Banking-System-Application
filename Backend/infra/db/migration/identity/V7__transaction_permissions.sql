-- V7: permissions for the Transaction service (money movement with maker-checker approval).
-- Idempotent, mirroring V6. The Transaction service reads these codes from the JWT.

insert into permissions (code, description)
values ('TRANSACTION_VIEW', 'View transactions, their status history and the approval inbox'),
       ('TRANSACTION_CREATE', 'Submit transfers, deposits, withdrawals and reversal requests (maker)'),
       ('TRANSACTION_APPROVE', 'Approve or reject transactions awaiting approval (checker)'),
       ('TRANSACTION_RETRY', 'Retry a failed or stuck transaction posting')
on conflict (code) do nothing;

-- ADMIN: everything.
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code in ('TRANSACTION_VIEW', 'TRANSACTION_CREATE', 'TRANSACTION_APPROVE', 'TRANSACTION_RETRY')
where r.name = 'ADMIN'
on conflict (role_id, permission_id) do nothing;

-- MANAGER (checker): also creates, approves/rejects and retries.
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code in ('TRANSACTION_VIEW', 'TRANSACTION_CREATE', 'TRANSACTION_APPROVE', 'TRANSACTION_RETRY')
where r.name = 'MANAGER'
on conflict (role_id, permission_id) do nothing;

-- TELLER (maker): submits and views; cannot approve.
-- LEDGER_POST is granted ONLY because the Transaction service forwards the caller's token to the Ledger when it posts
-- an auto-approved (below threshold) transaction. Replace with service-to-service credentials (see service-gaps S1).
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code in ('TRANSACTION_VIEW', 'TRANSACTION_CREATE', 'LEDGER_POST')
where r.name = 'TELLER'
on conflict (role_id, permission_id) do nothing;

-- AUDITOR: read-only.
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code = 'TRANSACTION_VIEW'
where r.name = 'AUDITOR'
on conflict (role_id, permission_id) do nothing;
