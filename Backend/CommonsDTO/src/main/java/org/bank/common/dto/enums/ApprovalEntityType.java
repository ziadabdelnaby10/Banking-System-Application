package org.bank.common.dto.enums;

/** The kind of record in the originating service that an approval task refers to. */
public enum ApprovalEntityType {
    ACCOUNT,
    CUSTOMER,
    CUSTOMER_KYC,
    TRANSACTION,
    USER_ROLE
}
