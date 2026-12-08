package org.bank.approval.repository;

import jakarta.validation.constraints.Size;
import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.enums.ApprovalStatus;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Optional filters of the task list; {@code from} is inclusive and {@code to} exclusive (on the creation time). */
public record ApprovalSearchCriteria(
        ApprovalStatus status,
        ApprovalEntityType entityType,
        UUID entityId,
        ApprovalAction action,
        UUID makerId,
        @Size(max = 80) String policyCode,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to) {
}
