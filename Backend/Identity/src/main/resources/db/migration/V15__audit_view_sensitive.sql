-- V15: AUDIT_VIEW_SENSITIVE (AU7). Callers without it get masked client IPs from the Audit service
-- once bank.audit.access.mask-ip=true. Idempotent.

insert into permissions (code, description)
values ('AUDIT_VIEW_SENSITIVE', 'See unmasked client IP addresses in audit records')
on conflict (code) do nothing;

insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code = 'AUDIT_VIEW_SENSITIVE'
where r.name in ('ADMIN', 'AUDITOR')
on conflict (role_id, permission_id) do nothing;
