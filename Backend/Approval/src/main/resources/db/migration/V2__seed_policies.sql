-- Default approval policies (ADR-005). Ids are fixed UUIDv7-shaped constants so the seed is repeatable.
-- threshold_amount null = always needs approval; the transfer threshold mirrors the Transaction service default.
insert into approval_policies (id, policy_code, description, threshold_amount, requires_checker, enabled)
values ('01900000-0000-7000-8000-000000000001', 'ACCOUNT_FREEZE', 'Freeze or unfreeze an account', null, true, true),
       ('01900000-0000-7000-8000-000000000002', 'ACCOUNT_CLOSE', 'Close an account', null, true, true),
       ('01900000-0000-7000-8000-000000000003', 'CUSTOMER_CLOSE', 'Close a customer', null, true, true),
       ('01900000-0000-7000-8000-000000000004', 'KYC_REVIEW', 'Review of a KYC record', null, true, true),
       ('01900000-0000-7000-8000-000000000005', 'HIGH_VALUE_TRANSFER', 'Transfer or cash movement at or above the threshold', 50000.00, true, true),
       ('01900000-0000-7000-8000-000000000006', 'TRANSACTION_REVERSAL', 'Reversal of a posted transaction', null, true, true),
       ('01900000-0000-7000-8000-000000000007', 'USER_ROLE_CHANGE', 'Change of the roles of a user', null, true, true)
on conflict (policy_code) do nothing;
