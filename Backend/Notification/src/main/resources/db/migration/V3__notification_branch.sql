-- V3: the branch a notification is about (N13). Copied from the originating event when it names one; notifications
-- with no branch (one-time codes, approval decisions) are visible only to branch-bypass roles once scoping is on.

alter table notifications add column branch_code varchar(20);
create index notifications_branch_created_idx on notifications (branch_code, created_at desc, id desc);
