package org.bank.audit.service;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.bank.audit.config.IntegrityProperties;
import org.bank.common.dto.response.AuditChainVerificationResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * AU9: checkpoints the chain head and verifies the chain on a schedule, so tampering is found without anyone calling
 * the verify endpoint. A failure logs an {@code AUDIT-ALERT} error and sets the {@code audit.integrity.broken} gauge
 * to 1; alert on either.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "bank.audit.integrity", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AuditIntegrityJob {

    private final AuditCheckpointService checkpoints;
    private final AuditChainService chain;
    private final IntegrityProperties properties;
    private final AtomicInteger broken = new AtomicInteger();

    public AuditIntegrityJob(AuditCheckpointService checkpoints, AuditChainService chain, IntegrityProperties properties,
                             ObjectProvider<MeterRegistry> metrics) {
        this.checkpoints = checkpoints;
        this.chain = chain;
        this.properties = properties;
        metrics.ifAvailable(registry -> registry.gauge("audit.integrity.broken", broken));
        if (!checkpoints.canSign()) {
            log.warn("bank.audit.integrity.signing-key is not set: audit checkpoints are not written and not verified");
        }
    }

    @Scheduled(fixedDelayString = "${bank.audit.integrity.checkpoint-interval:1h}",
            initialDelayString = "${bank.audit.integrity.initial-delay:5m}")
    public void checkpoint() {
        if (!checkpoints.canSign()) {
            return;
        }
        try {
            checkpoints.checkpoint();
        } catch (RuntimeException e) {
            log.error("Could not write an audit checkpoint", e);
        }
    }

    @Scheduled(fixedDelayString = "${bank.audit.integrity.verify-interval:6h}",
            initialDelayString = "${bank.audit.integrity.initial-delay:5m}")
    public void verify() {
        runVerification();
    }

    /** @return true when the chain and every checkpoint hold */
    public boolean runVerification() {
        boolean ok = true;
        AuditChainVerificationResponse result = chain.verify(null, null);
        if (!result.valid()) {
            ok = false;
            log.error("AUDIT-ALERT hash chain is broken at record {} after {} good records: {}", result.firstBrokenId(),
                    result.checkedRecords(), result.reason());
        }
        if (checkpoints.canSign()) {
            AuditCheckpointService.Verification verification = checkpoints.verify();
            if (!verification.valid()) {
                ok = false;
                log.error("AUDIT-ALERT checkpoint {} does not hold after {} good checkpoints: {}",
                        verification.failedCheckpointId(), verification.checked(), verification.problem());
            }
        }
        broken.set(ok ? 0 : 1);
        if (ok) {
            log.info("Audit integrity verified: {} records", result.checkedRecords());
        }
        return ok;
    }
}
