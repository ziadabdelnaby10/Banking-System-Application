-- V5: templates for events consumed from Kafka. Customer-facing ones are mailed to the customer's own address
-- (looked up from Customer); the two ops ones go to the operations mailbox.
insert into notification_templates (id, code, channel, subject_template, body_template, description, sensitive)
values (gen_random_uuid(), 'ACCOUNT_OPENED', 'EMAIL', 'Your account {{accountNumber}} is open',
        'Dear customer, your new account {{accountNumber}} has been opened.',
        'Account opened, sent to the account holder', false),
       (gen_random_uuid(), 'CUSTOMER_STATUS_CHANGED', 'EMAIL', 'Your customer profile is now {{status}}',
        'Dear customer, the status of your profile changed to {{status}}. Contact your branch if this is unexpected.',
        'Customer profile status change', false),
       (gen_random_uuid(), 'KYC_REVIEWED', 'EMAIL', 'Your identity verification was {{decision}}',
        'Dear customer, your identity verification was {{decision}}. Contact your branch for details.',
        'KYC review outcome', false),
       (gen_random_uuid(), 'APPROVAL_EXPIRED', 'EMAIL', 'Approval request {{reference}} expired',
        'Approval request {{reference}} expired without a decision.',
        'Operations alert: approval expired', false),
       (gen_random_uuid(), 'TRANSACTION_FAILED', 'EMAIL', 'Transaction {{reference}} failed',
        'Transaction {{reference}} failed. Check the transaction for the reason.',
        'Operations alert: transaction failed', false)
on conflict (code) do nothing;
