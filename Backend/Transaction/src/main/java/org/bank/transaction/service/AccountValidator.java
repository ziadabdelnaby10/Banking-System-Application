package org.bank.transaction.service;

import lombok.RequiredArgsConstructor;
import org.bank.common.dto.dto.AccountInfo;
import org.bank.common.dto.enums.AccountStatus;
import org.bank.common.exception.BusinessRuleException;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Checks that an account can take part in a new movement. Uses the Account service, so branch scope applies. */
@Component
@RequiredArgsConstructor
public class AccountValidator {

    private final AccountGateway accounts;

    /** The account must exist for the caller, be ACTIVE and hold the transaction's currency. */
    public AccountInfo requireUsable(UUID accountId, String currency) {
        AccountInfo account = accounts.find(accountId);
        if (account.status() != AccountStatus.ACTIVE) {
            throw new BusinessRuleException("Account " + accountId + " is " + account.status() + ", not ACTIVE");
        }
        if (!account.currency().equals(currency)) {
            throw new BusinessRuleException("Account " + accountId + " is held in " + account.currency()
                    + ", not " + currency);
        }
        return account;
    }
}
