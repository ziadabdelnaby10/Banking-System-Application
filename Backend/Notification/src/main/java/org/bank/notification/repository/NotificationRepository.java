package org.bank.notification.repository;

import org.bank.notification.model.Notification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID>, JpaSpecificationExecutor<Notification> {

    Optional<Notification> findByExternalId(String externalId);

    /**
     * Takes a transaction-scoped advisory lock for an external id, so concurrent requests with the same id run one
     * after another and the second one finds the first one's row instead of hitting the unique index.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtext(:key))) locked", nativeQuery = true)
    long lockExternalId(@Param("key") String key);

    /**
     * Ids of PENDING notifications that are due and not leased, oldest first. {@code FOR UPDATE SKIP LOCKED} lets
     * several instances poll at once without picking the same row; must run inside a transaction.
     */
    @Query(value = """
            select id from notifications
            where status = 'PENDING'
              and next_attempt_at <= :now
              and (locked_until is null or locked_until < :now)
            order by next_attempt_at
            limit :batchSize
            for update skip locked
            """, nativeQuery = true)
    List<UUID> lockDueIds(@Param("now") OffsetDateTime now, @Param("batchSize") int batchSize);
}
