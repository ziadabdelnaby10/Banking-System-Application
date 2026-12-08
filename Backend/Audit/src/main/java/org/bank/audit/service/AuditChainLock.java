package org.bank.audit.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Serialises appends. The hash chain is linear, so two concurrent writers must not both link to the same previous
 * record. A transaction-scoped advisory lock makes the second writer wait until the first commits; it is released
 * automatically on commit or rollback.
 */
@Component
@RequiredArgsConstructor
public class AuditChainLock {

    private static final long LOCK_KEY = 0x41554449544C4F47L; // "AUDITLOG"

    private final JdbcTemplate jdbc;

    @Transactional(propagation = Propagation.MANDATORY)
    public void acquire() {
        jdbc.queryForObject("select count(*) from (select pg_advisory_xact_lock(?)) locked", Long.class, LOCK_KEY);
    }
}
