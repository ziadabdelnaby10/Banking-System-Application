package org.bank.audit.service;

import org.bank.audit.model.AuditLog;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Computes the tamper-evidence hash of a record: SHA-256 over the previous record's hash and every business field
 * of this one. Fields are length-prefixed so {@code ("ab","c")} and {@code ("a","bc")} cannot collide.
 */
@Component
public class AuditHasher {

    /** Value of {@code prev_hash} for the first record of the chain. */
    public static final String GENESIS_HASH = "0".repeat(64);

    /**
     * @param canonicalPayload payload in canonical JSON form (see {@link PayloadCodec})
     */
    public String hash(AuditLog log, String canonicalPayload) {
        String material = Stream.of(
                        log.getPrevHash(),
                        Objects.toString(log.getActorId(), ""),
                        Objects.toString(log.getActorType(), ""),
                        log.getAction(),
                        log.getEntityType(),
                        Objects.toString(log.getEntityId(), ""),
                        canonicalPayload,
                        Objects.toString(log.getIpAddress(), ""),
                        log.getCorrelationId(),
                        log.getSourceService(),
                        // The database keeps microseconds; hash exactly what it will return.
                        log.getCreatedAt().toInstant().truncatedTo(ChronoUnit.MICROS).toString())
                .map(value -> value.length() + ":" + value)
                .collect(Collectors.joining("|"));
        return sha256Hex(material);
    }

    private static String sha256Hex(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }
}
