package org.bank.audit.service;

import org.bank.common.dto.response.AuditChainVerificationResponse;

public interface AuditChainService {

    /**
     * Recomputes the hash chain.
     *
     * @param fromId first record id to check, or null for the start of the chain
     * @param toId   last record id to check, or null for the end of the chain
     */
    AuditChainVerificationResponse verify(Long fromId, Long toId);
}
