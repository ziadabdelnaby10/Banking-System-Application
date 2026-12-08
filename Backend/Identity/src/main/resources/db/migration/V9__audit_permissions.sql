-- V9: permissions for the Audit service (append-only audit trail with a verifiable hash chain).
-- Idempotent, mirroring V8. The Audit service reads these codes from the JWT.

insert into permissions (code, description)
values ('AUDIT_RECORD', 'Append an event to the audit trail (trusted callers only)'),
       ('AUDIT_VIEW', 'Search and read the audit trail'),
       ('AUDIT_VERIFY', 'Verify the integrity (hash chain) of the audit trail')
on conflict (code) do nothing;

-- ADMIN: everything.
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code in ('AUDIT_RECORD', 'AUDIT_VIEW', 'AUDIT_VERIFY')
where r.name = 'ADMIN'
on conflict (role_id, permission_id) do nothing;

-- AUDITOR: read and verify, never write.
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code in ('AUDIT_VIEW', 'AUDIT_VERIFY')
where r.name = 'AUDITOR'
on conflict (role_id, permission_id) do nothing;
