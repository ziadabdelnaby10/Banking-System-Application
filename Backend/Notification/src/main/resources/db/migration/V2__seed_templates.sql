-- V2: default templates. Placeholders use {{name}}.
insert into notification_templates (id, code, channel, subject_template, body_template, description, sensitive)
values (gen_random_uuid(), 'MFA_CODE', 'EMAIL', 'Your verification code',
        'Your verification code is {{code}}. It expires in {{minutes}} minutes. If you did not try to sign in, contact your branch.',
        'One-time sign-in code (Identity MFA)', true),
       (gen_random_uuid(), 'ACCOUNT_STATUS_CHANGED', 'EMAIL', 'Your account {{accountNumber}} is now {{status}}',
        'Dear customer, the status of account {{accountNumber}} changed to {{status}}.',
        'Account freeze, unfreeze or closure', false),
       (gen_random_uuid(), 'APPROVAL_DECISION', 'EMAIL', 'Your request was {{decision}}',
        'Your request {{reference}} was {{decision}}.',
        'Maker-checker decision for the submitting employee', false),
       (gen_random_uuid(), 'TRANSACTION_POSTED', 'EMAIL', 'Transaction {{reference}} completed',
        'Transaction {{reference}} on account {{accountNumber}} was completed.',
        'Posted transaction alert', false)
on conflict (code) do nothing;
