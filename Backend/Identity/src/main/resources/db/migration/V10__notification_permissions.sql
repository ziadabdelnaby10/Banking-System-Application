-- V10: permissions for the Notification service (templated email delivery with retries).
-- Idempotent, mirroring V8/V9. The Notification service reads these codes from the JWT.

insert into permissions (code, description)
values ('NOTIFICATION_SEND', 'Queue a notification (trusted callers; staff who trigger customer messages)'),
       ('NOTIFICATION_VIEW', 'Search and read notifications and their delivery attempts'),
       ('NOTIFICATION_RETRY', 'Retry a failed notification or cancel a pending one'),
       ('NOTIFICATION_TEMPLATE_MANAGE', 'Create and change notification templates')
on conflict (code) do nothing;

-- ADMIN: everything.
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code in ('NOTIFICATION_SEND', 'NOTIFICATION_VIEW', 'NOTIFICATION_RETRY',
                                          'NOTIFICATION_TEMPLATE_MANAGE')
where r.name = 'ADMIN'
on conflict (role_id, permission_id) do nothing;

-- MANAGER: send, view and operate on failures.
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code in ('NOTIFICATION_SEND', 'NOTIFICATION_VIEW', 'NOTIFICATION_RETRY')
where r.name = 'MANAGER'
on conflict (role_id, permission_id) do nothing;

-- TELLER: may queue a message; cannot read other messages.
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code = 'NOTIFICATION_SEND'
where r.name = 'TELLER'
on conflict (role_id, permission_id) do nothing;

-- AUDITOR: read only.
insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code = 'NOTIFICATION_VIEW'
where r.name = 'AUDITOR'
on conflict (role_id, permission_id) do nothing;
