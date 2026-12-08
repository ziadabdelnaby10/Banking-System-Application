package org.bank.common.dto.dto;

import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.enums.ApprovalStatus;

import java.util.UUID;

/**
 * Payload of the {@code approval.*} outbox events. The originating service uses {@code entityType} / {@code entityId} /
 * {@code action} to apply or discard the operation once it consumes the event.
 */
public record ApprovalDecision(
        UUID approvalId,
        ApprovalEntityType entityType,
        UUID entityId,
        ApprovalAction action,
        ApprovalStatus status,
        UUID makerId,
        UUID actorId,
        String reason) {
}
