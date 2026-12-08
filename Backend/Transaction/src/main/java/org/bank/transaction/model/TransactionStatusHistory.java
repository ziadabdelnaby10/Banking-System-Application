package org.bank.transaction.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.util.UuidV7Generator;
import org.hibernate.annotations.Immutable;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Append-only audit row for one status change. */
@Getter
@Immutable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "transaction_status_history")
public class TransactionStatusHistory {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false, length = 30)
    private TransactionStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false, length = 30)
    private TransactionStatus toStatus;

    @Column(name = "reason", updatable = false, length = 500)
    private String reason;

    @Column(name = "changed_by", updatable = false)
    private UUID changedBy;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private OffsetDateTime changedAt;

    public static TransactionStatusHistory of(UUID transactionId, TransactionStatus from, TransactionStatus to,
                                              String reason, UUID changedBy, OffsetDateTime changedAt) {
        TransactionStatusHistory h = new TransactionStatusHistory();
        h.transactionId = transactionId;
        h.fromStatus = from;
        h.toStatus = to;
        h.reason = reason;
        h.changedBy = changedBy;
        h.changedAt = changedAt;
        return h;
    }

    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = UuidV7Generator.generateUUIDV7();
        }
    }
}
