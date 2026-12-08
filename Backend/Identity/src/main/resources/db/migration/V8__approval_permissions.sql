-- V8: permissions for the Approval service (maker-checker tasks and policies, ADR-005).
-- Idempotent, mirroring V7. The Approval service reads these codes from the JWT.

insert into permissions (code, description)
values ('APPROVAL_VIEW', 'View approval tasks (checker inbox) and policies'),
       ('APPROVAL_CREATE', 'Submit an operation for approval and cancel own pending tasks (maker)'),
       ('APPROVAL_DECIDE', 'Approve or reject approval tasks (checker)'),
       ('APPROVAL_POLICY_MANAGE', 'Change approval policies and thresholds')
on conflict (code) do nothing;

-- ADMIN: everything.
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code in ('APPROVAL_VIEW', 'APPROVAL_CREATE', 'APPROVAL_DECIDE', 'APPROVAL_POLICY_MANAGE')
where r.name = 'ADMIN'
on conflict (role_id, permission_id) do nothing;

-- MANAGER (checker): views, submits and decides; cannot change policies.
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code in ('APPROVAL_VIEW', 'APPROVAL_CREATE', 'APPROVAL_DECIDE')
where r.name = 'MANAGER'
on conflict (role_id, permission_id) do nothing;

-- TELLER (maker): submits and views own branch tasks; cannot decide.
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code in ('APPROVAL_VIEW', 'APPROVAL_CREATE')
where r.name = 'TELLER'
on conflict (role_id, permission_id) do nothing;

-- AUDITOR: read-only.
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code = 'APPROVAL_VIEW'
where r.name = 'AUDITOR'
on conflict (role_id, permission_id) do nothing;
