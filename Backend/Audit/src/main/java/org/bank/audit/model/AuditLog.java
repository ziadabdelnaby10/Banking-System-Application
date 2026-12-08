package org.bank.audit.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.bank.common.dto.enums.AuditActorType;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One record of the append-only audit trail. Immutable: Hibernate never issues an UPDATE for it and the database
 * rejects UPDATE/DELETE with triggers. {@code prevHash} and {@code recordHash} link it into the hash chain.
 */
@Getter
@Immutable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "audit_logs")
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "actor_id", updatable = false)
    private UUID actorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_type", updatable = false, length = 50)
    private AuditActorType actorType;

    @Column(name = "action", nullable = false, updatable = false, length = 120)
    private String action;

    @Column(name = "entity_type", nullable = false, updatable = false, length = 80)
    private String entityType;

    @Column(name = "entity_id", updatable = false, length = 64)
    private String entityId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload_json", nullable = false, updatable = false)
    private String payloadJson;

    @Column(name = "ip_address", updatable = false, length = 45)
    private String ipAddress;

    @Column(name = "correlation_id", nullable = false, updatable = false, length = 64)
    private String correlationId;

    @Column(name = "source_service", nullable = false, updatable = false, length = 60)
    private String sourceService;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "prev_hash", updatable = false, length = 64, columnDefinition = "char(64)")
    private String prevHash;

    @Column(name = "record_hash", updatable = false, length = 64, columnDefinition = "char(64)")
    private String recordHash;

    /** Branch the record is about, when the event named one; not part of the record hash. */
    @Column(name = "branch_code", updatable = false, length = 20)
    private String branchCode;

    @Builder
    AuditLog(UUID actorId, AuditActorType actorType, String action, String entityType, String entityId,
             String payloadJson, String ipAddress, String correlationId, String sourceService,
             OffsetDateTime createdAt, String prevHash, String recordHash, String branchCode) {
        this.actorId = actorId;
        this.actorType = actorType;
        this.action = action;
        this.entityType = entityType;
        this.entityId = entityId;
        this.payloadJson = payloadJson;
        this.ipAddress = ipAddress;
        this.correlationId = correlationId;
        this.sourceService = sourceService;
        this.createdAt = createdAt;
        this.prevHash = prevHash;
        this.recordHash = recordHash;
        this.branchCode = branchCode;
    }
}
