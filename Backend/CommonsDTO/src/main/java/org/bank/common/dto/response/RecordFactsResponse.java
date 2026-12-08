package org.bank.common.dto.response;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * What the owning service says about a record that an approval task refers to. {@code amount} and {@code currency}
 * are null for records that carry no amount (an account).
 */
public record RecordFactsResponse(UUID id, String branchCode, BigDecimal amount, String currency) {
}
