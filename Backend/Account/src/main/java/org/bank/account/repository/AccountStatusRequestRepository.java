package org.bank.account.repository;

import jakarta.persistence.LockModeType;
import org.bank.account.model.AccountStatusRequest;
import org.bank.account.model.AccountStatusRequestState;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AccountStatusRequestRepository extends JpaRepository<AccountStatusRequest, UUID> {

    boolean existsByAccountIdAndState(UUID accountId, AccountStatusRequestState state);

    /** Locks the row so two deliveries of the same decision cannot both apply it. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from AccountStatusRequest r where r.approvalTaskId = :taskId")
    Optional<AccountStatusRequest> findByApprovalTaskIdForUpdate(@Param("taskId") UUID taskId);
}
