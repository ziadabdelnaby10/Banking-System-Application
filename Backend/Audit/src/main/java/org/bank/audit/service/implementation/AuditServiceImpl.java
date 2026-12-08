package org.bank.audit.service.implementation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bank.audit.mapper.AuditMapper;
import org.bank.audit.config.AccessProperties;
import org.bank.common.security.access.BranchAccessEvaluator;
import org.bank.audit.mapper.PageResponses;
import org.bank.audit.model.AuditLog;
import org.bank.audit.repository.AuditLogRepository;
import org.bank.audit.repository.AuditSearchCriteria;
import org.bank.audit.repository.AuditSpecifications;
import org.bank.audit.service.AuditChainLock;
import org.bank.audit.service.AuditHasher;
import org.bank.audit.service.AuditResponseMasker;
import org.bank.audit.service.AuditService;
import org.bank.audit.service.PayloadCodec;
import org.bank.audit.service.PayloadSanitizer;
import org.bank.common.dto.request.RecordAuditEventRequest;
import org.bank.common.dto.response.AuditLogResponse;
import org.bank.common.dto.response.PageResponse;
import org.bank.common.exception.ResourceNotFoundException;
import org.bank.common.security.correlation.CorrelationIds;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditServiceImpl implements AuditService {

    private final AuditLogRepository logs;
    private final AuditMapper mapper;
    private final PayloadSanitizer sanitizer;
    private final PayloadCodec codec;
    private final AuditHasher hasher;
    private final AuditChainLock chainLock;
    private final BranchAccessEvaluator branchAccess;
    private final AccessProperties access;
    private final AuditResponseMasker masker;
    private final Clock clock;

    @Override
    @Transactional
    public AuditLogResponse record(RecordAuditEventRequest request) {
        String payload = codec.toCanonical(sanitizer.sanitize(request.payload()));

        // Only one writer at a time may read the chain head and append after it.
        chainLock.acquire();
        String previousHash = logs.findFirstByOrderByIdDesc().map(AuditLog::getRecordHash).orElse(AuditHasher.GENESIS_HASH);

        AuditLog.AuditLogBuilder draft = AuditLog.builder()
                .actorId(request.actorId())
                .actorType(request.actorType())
                .action(request.action())
                .entityType(request.entityType())
                .entityId(request.entityId())
                .payloadJson(payload)
                .ipAddress(request.ipAddress())
                .correlationId(correlationIdOf(request))
                .sourceService(request.sourceService())
                .createdAt(OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS))
                .branchCode(branchOf(request.payload()))
                .prevHash(previousHash);
        String hash = hasher.hash(draft.build(), payload);
        AuditLog saved = logs.saveAndFlush(draft.recordHash(hash).build());

        log.debug("Audit record {} appended: action={} entity={}/{}", saved.getId(), saved.getAction(),
                saved.getEntityType(), saved.getEntityId());
        return mapper.toResponse(saved);
    }

    @Override
    public AuditLogResponse get(Long id) {
        AuditLog record = logs.findById(id).orElseThrow(() -> new ResourceNotFoundException("Audit record", id));
        if (access.branchScope()) {
            // Outside the caller's branch (or without a branch, for a branch-bound caller) it is reported as not found.
            String restricted = branchAccess.restrictedBranch().orElse(null);
            if (restricted != null && !restricted.equalsIgnoreCase(record.getBranchCode())) {
                throw new ResourceNotFoundException("Audit record", id);
            }
        }
        return masker.mask(mapper.toResponse(record));
    }

    @Override
    public PageResponse<AuditLogResponse> search(AuditSearchCriteria criteria, Pageable pageable) {
        String restricted = access.branchScope() ? branchAccess.restrictedBranch().orElse(null) : null;
        return PageResponses.from(logs.findAll(AuditSpecifications.matching(criteria, restricted), pageable),
                record -> masker.mask(mapper.toResponse(record)));
    }

    /** The branch an event names in its payload, or null when it names none (or something that is not a branch code). */
    private static String branchOf(Map<String, Object> payload) {
        if (payload == null || !(payload.get("branchCode") instanceof String branch)) {
            return null;
        }
        String normalised = branch.trim().toUpperCase(Locale.ROOT);
        return normalised.isEmpty() || normalised.length() > 20 ? null : normalised;
    }

    private static String correlationIdOf(RecordAuditEventRequest request) {
        if (request.correlationId() != null && !request.correlationId().isBlank()) {
            return request.correlationId();
        }
        String current = CorrelationIds.current();
        return current != null && !current.isBlank() ? current : UUID.randomUUID().toString();
    }
}
