package org.bank.common.dto.dto;

import org.bank.common.dto.response.TransactionResponse;

/** Result of a create call: {@code created} is false when an earlier identical request is replayed. */
public record TransactionOutcome(TransactionResponse transaction, boolean created) {
}
