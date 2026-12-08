package org.bank.audit.repository;

import org.bank.audit.model.AuditLog;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long>, JpaSpecificationExecutor<AuditLog> {

    /** The chain head: the record the next one links to. */
    Optional<AuditLog> findFirstByOrderByIdDesc();

    /** The record just before {@code id}, used to anchor verification that starts in the middle of the chain. */
    Optional<AuditLog> findFirstByIdLessThanOrderByIdDesc(Long id);

    /** Keyset page of the chain, oldest first (no OFFSET, so it stays fast on a long trail). */
    List<AuditLog> findByIdGreaterThanOrderByIdAsc(Long afterId, Pageable page);

    List<AuditLog> findByIdGreaterThanAndIdLessThanEqualOrderByIdAsc(Long afterId, Long toId, Pageable page);
}
