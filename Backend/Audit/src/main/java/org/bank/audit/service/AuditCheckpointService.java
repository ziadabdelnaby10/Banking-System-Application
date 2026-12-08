package org.bank.audit.service;

import lombok.extern.slf4j.Slf4j;
import org.bank.audit.config.IntegrityProperties;
import org.bank.audit.model.AuditLog;
import org.bank.audit.repository.AuditLogRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * AU3: signed anchors for the hash chain. A checkpoint is the head record id and hash, signed with an HMAC key that
 * lives outside the database. Verification fails when a checkpoint was altered, when its record is gone (the newest
 * records were deleted) or when the record's hash differs (the chain was rewritten).
 */
@Slf4j
@Service
@Transactional(readOnly = true)
public class AuditCheckpointService {

    private static final int PAGE_SIZE = 500;

    private final AuditLogRepository logs;
    private final JdbcTemplate jdbc;
    private final IntegrityProperties properties;
    private final Clock clock;

    public AuditCheckpointService(AuditLogRepository logs, JdbcTemplate jdbc, IntegrityProperties properties, Clock clock) {
        this.logs = logs;
        this.jdbc = jdbc;
        this.properties = properties;
        this.clock = clock;
    }

    public boolean canSign() {
        return !properties.signingKey().isBlank();
    }

    /** @return the checkpoint written, or empty when the chain is empty or has not grown since the last checkpoint */
    @Transactional
    public Optional<Checkpoint> checkpoint() {
        requireKey();
        AuditLog head = logs.findFirstByOrderByIdDesc().orElse(null);
        if (head == null) {
            return Optional.empty();
        }
        Long lastCheckpointed = jdbc.queryForObject("select coalesce(max(last_log_id), 0) from audit_checkpoints", Long.class);
        if (lastCheckpointed != null && lastCheckpointed >= head.getId()) {
            return Optional.empty();
        }
        OffsetDateTime now = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        String signature = sign(head.getId(), head.getRecordHash(), now);
        Long id = jdbc.queryForObject("""
                insert into audit_checkpoints (last_log_id, head_hash, signature, created_at) values (?, ?, ?, ?)
                returning id""", Long.class, head.getId(), head.getRecordHash(), signature, now);
        // The log stream is an anchor of its own: it is shipped away from the database.
        log.info("AUDIT-CHECKPOINT id={} lastLogId={} headHash={} signature={}", id, head.getId(), head.getRecordHash(),
                signature);
        return Optional.of(new Checkpoint(id, head.getId(), head.getRecordHash(), signature, now));
    }

    /** Checks every checkpoint, oldest first, and reports the first that does not hold. */
    public Verification verify() {
        requireKey();
        long checked = 0;
        long afterId = 0;
        while (true) {
            List<Checkpoint> page = jdbc.query("""
                    select id, last_log_id, head_hash, signature, created_at from audit_checkpoints
                    where id > ? order by id limit ?""",
                    (rs, row) -> new Checkpoint(rs.getLong("id"), rs.getLong("last_log_id"), rs.getString("head_hash"),
                            rs.getString("signature"), rs.getObject("created_at", OffsetDateTime.class)),
                    afterId, PAGE_SIZE);
            if (page.isEmpty()) {
                return new Verification(true, checked, null, null);
            }
            for (Checkpoint checkpoint : page) {
                String problem = problemWith(checkpoint);
                if (problem != null) {
                    return new Verification(false, checked, checkpoint.id(), problem);
                }
                afterId = checkpoint.id();
                checked++;
            }
        }
    }

    private String problemWith(Checkpoint checkpoint) {
        String expected = sign(checkpoint.lastLogId(), checkpoint.headHash(), checkpoint.createdAt());
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), checkpoint.signature().getBytes(StandardCharsets.UTF_8))) {
            return "The checkpoint signature is not valid (the checkpoint was modified or signed with another key)";
        }
        AuditLog record = logs.findById(checkpoint.lastLogId()).orElse(null);
        if (record == null) {
            return "The record the checkpoint points to no longer exists (the newest records were removed)";
        }
        if (!checkpoint.headHash().equals(record.getRecordHash())) {
            return "The record the checkpoint points to has a different hash (the chain was rewritten)";
        }
        return null;
    }

    private String sign(long lastLogId, String headHash, OffsetDateTime createdAt) {
        String material = lastLogId + "|" + headHash + "|" + createdAt.toInstant().truncatedTo(ChronoUnit.MICROS);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(properties.signingKey().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(material.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }

    private void requireKey() {
        if (!canSign()) {
            throw new IllegalStateException("bank.audit.integrity.signing-key is not set");
        }
    }

    public record Checkpoint(long id, long lastLogId, String headHash, String signature, OffsetDateTime createdAt) {
    }

    /** @param failedCheckpointId the first checkpoint that does not hold, or null when all do */
    public record Verification(boolean valid, long checked, Long failedCheckpointId, String problem) {
    }
}
