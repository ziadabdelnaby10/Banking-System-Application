-- AP7: every policy edit is recorded with its before and after values.
create table approval_policy_history (
    id bigint generated always as identity primary key,
    policy_code varchar(80) not null,
    changed_by uuid not null,
    changed_at timestamptz not null,
    old_threshold numeric(19, 2),
    new_threshold numeric(19, 2),
    old_requires_checker boolean not null,
    new_requires_checker boolean not null,
    old_enabled boolean not null,
    new_enabled boolean not null,
    old_description varchar(255),
    new_description varchar(255)
);

create index approval_policy_history_code_idx on approval_policy_history (policy_code, id desc);
