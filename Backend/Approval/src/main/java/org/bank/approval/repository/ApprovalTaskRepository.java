package org.bank.approval.repository;

import org.bank.approval.model.ApprovalTask;
import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.enums.ApprovalStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface ApprovalTaskRepository extends JpaRepository<ApprovalTask, UUID>, JpaSpecificationExecutor<ApprovalTask> {

    /** Backed by the partial unique index approvals_open_task_uk. */
    boolean existsByEntityTypeAndEntityIdAndActionAndStatus(ApprovalEntityType entityType, UUID entityId,
                                                            ApprovalAction action, ApprovalStatus status);

    /** Oldest first, so a backlog is worked through in order. */
    @Query("select t.id from ApprovalTask t where t.status = :status and t.createdAt < :cutoff order by t.createdAt")
    List<UUID> findIdsByStatusAndCreatedAtBefore(@Param("status") ApprovalStatus status,
                                                 @Param("cutoff") OffsetDateTime cutoff, Pageable page);
}
