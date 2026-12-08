package org.bank.transaction.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.bank.common.util.UuidV7Generator;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Remembers an {@code Idempotency-Key} of one caller and the request it was first used with. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "idempotency_keys")
public class IdempotencyKey {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "key_value", nullable = false, updatable = false, length = 128)
    private String keyValue;

    @Column(name = "request_hash", nullable = false, updatable = false, length = 64)
    private String requestHash;

    @Column(name = "resource_type", nullable = false, updatable = false, length = 40)
    private String resourceType;

    @Column(name = "resource_id", nullable = false, updatable = false)
    private UUID resourceId;

    @Column(name = "correlation_id", nullable = false, updatable = false, length = 64)
    private String correlationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private OffsetDateTime expiresAt;

    public static IdempotencyKey create(UUID createdBy, String keyValue, String requestHash, String resourceType,
                                        UUID resourceId, String correlationId, OffsetDateTime createdAt,
                                        OffsetDateTime expiresAt) {
        IdempotencyKey idempotencyKey = new IdempotencyKey();
        idempotencyKey.createdBy = createdBy;
        idempotencyKey.keyValue = keyValue;
        idempotencyKey.requestHash = requestHash;
        idempotencyKey.resourceType = resourceType;
        idempotencyKey.resourceId = resourceId;
        idempotencyKey.correlationId = correlationId;
        idempotencyKey.createdAt = createdAt;
        idempotencyKey.expiresAt = expiresAt;
        return idempotencyKey;
    }

    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = UuidV7Generator.generateUUIDV7();
        }
    }
}
