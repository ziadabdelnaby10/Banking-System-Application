package org.bank.audit.service;

import org.bank.common.dto.request.RecordAuditEventRequest;
import org.bank.common.dto.response.AuditLogResponse;
import org.bank.common.dto.response.PageResponse;
import org.bank.audit.repository.AuditSearchCriteria;
import org.springframework.data.domain.Pageable;

public interface AuditService {

    /** Appends a record to the hash chain. */
    AuditLogResponse record(RecordAuditEventRequest request);

    AuditLogResponse get(Long id);

    PageResponse<AuditLogResponse> search(AuditSearchCriteria criteria, Pageable pageable);
}
