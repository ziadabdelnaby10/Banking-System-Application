-- V14: per-entity-type approver permissions (AP4 / I3). A checker needs APPROVAL_DECIDE plus the permission for the
-- kind of record being decided, once the Approval service runs with bank.approval.per-type-decide.enabled=true.
-- Idempotent. Existing ADMIN and MANAGER (checker) roles keep deciding everything, so behaviour is unchanged.

insert into permissions (code, description)
values ('APPROVAL_DECIDE_ACCOUNT', 'Decide account approval tasks (freeze, unfreeze, close)'),
       ('APPROVAL_DECIDE_CUSTOMER', 'Decide customer approval tasks'),
       ('APPROVAL_DECIDE_CUSTOMER_KYC', 'Decide customer KYC approval tasks'),
       ('APPROVAL_DECIDE_TRANSACTION', 'Decide transaction approval tasks (high value, reversal)'),
       ('APPROVAL_DECIDE_USER_ROLE', 'Decide user role approval tasks')
on conflict (code) do nothing;

insert into role_permissions (role_id, permission_id)
select r.id, p.id
from roles r
         join permissions p on p.code in ('APPROVAL_DECIDE_ACCOUNT', 'APPROVAL_DECIDE_CUSTOMER',
                                          'APPROVAL_DECIDE_CUSTOMER_KYC', 'APPROVAL_DECIDE_TRANSACTION',
                                          'APPROVAL_DECIDE_USER_ROLE')
where r.name in ('ADMIN', 'MANAGER')
on conflict (role_id, permission_id) do nothing;
