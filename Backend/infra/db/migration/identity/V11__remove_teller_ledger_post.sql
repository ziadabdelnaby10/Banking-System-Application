-- V11: tellers no longer need LEDGER_POST.
-- V7 granted it only because the Transaction service forwarded the caller's token to the Ledger. Posting is now done
-- with the Transaction service's own client-credentials token (bank.identity.service-clients), so the permission is
-- removed from the teller role. Closes the S1/T1 trade-off.

delete
from role_permissions
where role_id = (select id from roles where name = 'TELLER')
  and permission_id = (select id from permissions where code = 'LEDGER_POST');
