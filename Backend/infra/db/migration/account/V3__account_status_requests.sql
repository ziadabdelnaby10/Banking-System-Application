-- Maker-checker (ADR-005): a freeze, unfreeze or close is stored here as a request while the Approval service decides.
-- The account is changed only when the approval event arrives; the row records how the request ended.
create table account_status_requests
(
    id               uuid primary key,
    account_id       uuid         not null references accounts (id),
    action           varchar(20)  not null,
    reason           varchar(500) not null,
    requested_by     uuid         not null,
    approval_task_id uuid         not null,
    state            varchar(20)  not null,
    outcome_note     varchar(500),
    correlation_id   varchar(64),
    created_at       timestamptz  not null default now(),
    decided_at       timestamptz,
    constraint account_status_requests_task_uk unique (approval_task_id),
    constraint account_status_requests_action_chk check (action in ('FREEZE', 'UNFREEZE', 'CLOSE')),
    constraint account_status_requests_state_chk check (state in ('PENDING', 'APPLIED', 'REJECTED', 'CANCELLED', 'FAILED'))
);

-- At most one open request per account.
create unique index account_status_requests_pending_uk on account_status_requests (account_id) where state = 'PENDING';
create index account_status_requests_account_idx on account_status_requests (account_id, created_at desc);
