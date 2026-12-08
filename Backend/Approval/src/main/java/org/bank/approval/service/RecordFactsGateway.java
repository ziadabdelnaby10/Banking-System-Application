package org.bank.approval.service;

import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.response.RecordFactsResponse;

import java.util.UUID;

/** Port to the service that owns a record an approval task refers to. Calls carry a service token. */
public interface RecordFactsGateway {

    /** Whether this gateway can describe records of the given type. */
    boolean supports(ApprovalEntityType type);

    /** @throws org.bank.common.exception.ResourceNotFoundException when the record is unknown */
    RecordFactsResponse find(ApprovalEntityType type, UUID id);
}
