package org.bank.audit.service.implementation;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.bank.audit.model.AuditLog;
import org.bank.audit.repository.AuditLogRepository;
import org.bank.audit.service.AuditChainService;
import org.bank.audit.service.AuditHasher;
import org.bank.audit.service.PayloadCodec;
import org.bank.common.dto.response.AuditChainVerificationResponse;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditChainServiceImpl implements AuditChainService {

    private static final int PAGE_SIZE = 500;

    private final AuditLogRepository logs;
    private final AuditHasher hasher;
    private final PayloadCodec codec;
    private final EntityManager entityManager;

    @Override
    public AuditChainVerificationResponse verify(Long fromId, Long toId) {
        long afterId = fromId == null ? 0 : Math.max(fromId - 1, 0);
        String expectedPrev = logs.findFirstByIdLessThanOrderByIdDesc(afterId + 1)
                .map(AuditLog::getRecordHash).orElse(AuditHasher.GENESIS_HASH);
        long checked = 0;

        while (true) {
            List<AuditLog> page = toId == null
                    ? logs.findByIdGreaterThanOrderByIdAsc(afterId, PageRequest.of(0, PAGE_SIZE))
                    : logs.findByIdGreaterThanAndIdLessThanEqualOrderByIdAsc(afterId, toId, PageRequest.of(0, PAGE_SIZE));
            if (page.isEmpty()) {
                return new AuditChainVerificationResponse(true, checked, null, null);
            }
            for (AuditLog record : page) {
                String problem = problemWith(record, expectedPrev);
                if (problem != null) {
                    return new AuditChainVerificationResponse(false, checked, record.getId(), problem);
                }
                expectedPrev = record.getRecordHash();
                afterId = record.getId();
                checked++;
            }
            // Keep memory flat on a long trail.
            entityManager.clear();
        }
    }

    private String problemWith(AuditLog record, String expectedPrev) {
        if (!expectedPrev.equals(record.getPrevHash())) {
            return "The record does not link to the previous record (a record was removed, inserted or reordered)";
        }
        String recomputed = hasher.hash(record, codec.normalise(record.getPayloadJson()));
        if (!recomputed.equals(record.getRecordHash())) {
            return "The record content does not match its stored hash (it was modified)";
        }
        return null;
    }
}
