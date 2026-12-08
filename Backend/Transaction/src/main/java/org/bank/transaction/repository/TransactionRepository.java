package org.bank.transaction.repository;

import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.dto.enums.TransactionType;
import org.bank.transaction.model.Transaction;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, UUID>, JpaSpecificationExecutor<Transaction> {

    @Query(value = "select nextval('transaction_ref_seq')", nativeQuery = true)
    long nextReferenceNumber();

    boolean existsByReversalOfAndStatusIn(UUID reversalOf, Collection<TransactionStatus> statuses);

    /**
     * Takes a transaction-scoped advisory lock for an account, released at commit. Concurrent submissions debiting the
     * same account run one after another, so each sees the previous one's row when it sums the day's total.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtext(:key))) locked", nativeQuery = true)
    long lockAccountForLimits(@Param("key") String key);

    /** Oldest first: ids of transactions in {@code status} not touched since {@code before} (stuck-posting recovery). */
    @Query("select t.id from Transaction t where t.status = :status and t.updatedAt < :before order by t.updatedAt")
    List<UUID> findIdsByStatusAndUpdatedAtBefore(@Param("status") TransactionStatus status,
                                                 @Param("before") OffsetDateTime before, Pageable pageable);

    /** Row-locks the transaction so two deliveries of the same decision cannot be applied twice. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Transaction t where t.approvalTaskId = :taskId")
    Optional<Transaction> findByApprovalTaskIdForUpdate(@Param("taskId") UUID taskId);

    /** Amount already debited from the account since {@code since}; served by transactions_from_account_idx. */
    @Query("""
            select coalesce(sum(t.amount), 0) from Transaction t
            where t.fromAccountId = :accountId
              and t.createdAt >= :since
              and t.status in :statuses
              and t.type <> :excludedType
            """)
    BigDecimal sumDebited(@Param("accountId") UUID accountId, @Param("since") OffsetDateTime since,
                          @Param("statuses") Collection<TransactionStatus> statuses,
                          @Param("excludedType") TransactionType excludedType);
}
