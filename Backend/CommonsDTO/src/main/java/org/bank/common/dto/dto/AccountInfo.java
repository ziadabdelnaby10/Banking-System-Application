package org.bank.common.dto.dto;

import org.bank.common.dto.enums.AccountStatus;

import java.util.UUID;

/** The part of an account the Transaction service needs to decide whether it can take part in a movement. */
public record AccountInfo(UUID id, String branchCode, String currency, AccountStatus status) {
}
