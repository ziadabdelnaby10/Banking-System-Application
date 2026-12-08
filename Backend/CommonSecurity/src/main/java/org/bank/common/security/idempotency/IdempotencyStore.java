package org.bank.common.security.idempotency;

import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.util.Optional;

/**
 * JDBC access to {@code idempotency_records} (PostgreSQL). Every call is its own statement, so a claim is
 * visible to concurrent requests at once.
 */
public class IdempotencyStore {

    /** A stored entry. {@code completed} is false while the first request is still running. */
    public record Entry(String requestHash, boolean completed, int responseStatus, String responseHeaders,
                        String contentType, String responseBody) {
    }

    private final JdbcTemplate jdbc;

    public IdempotencyStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns true when this request now owns the key; false when another entry exists. */
    public boolean claim(String owner, String key, String requestHash, Duration ttl, Duration inProgressTtl) {
        jdbc.update("""
                delete from idempotency_records
                 where owner = ? and key_value = ?
                   and (expires_at < now()
                        or (status = 'IN_PROGRESS' and created_at < now() - make_interval(secs => ?)))
                """, owner, key, inProgressTtl.toSeconds());
        int inserted = jdbc.update("""
                insert into idempotency_records (owner, key_value, request_hash, status, expires_at)
                values (?, ?, ?, 'IN_PROGRESS', now() + make_interval(secs => ?))
                on conflict (owner, key_value) do nothing
                """, owner, key, requestHash, ttl.toSeconds());
        return inserted == 1;
    }

    public Optional<Entry> find(String owner, String key) {
        return jdbc.query("""
                select request_hash, status, response_status, response_headers, content_type, response_body
                  from idempotency_records where owner = ? and key_value = ?
                """, (rs, row) -> new Entry(
                        rs.getString("request_hash"),
                        "COMPLETED".equals(rs.getString("status")),
                        rs.getInt("response_status"),
                        rs.getString("response_headers"),
                        rs.getString("content_type"),
                        rs.getString("response_body")),
                owner, key).stream().findFirst();
    }

    public void complete(String owner, String key, int status, String headers, String contentType, String body) {
        jdbc.update("""
                update idempotency_records
                   set status = 'COMPLETED', response_status = ?, response_headers = ?, content_type = ?,
                       response_body = ?
                 where owner = ? and key_value = ?
                """, status, headers, contentType, body, owner, key);
    }

    /** Frees the key so the client can retry after a failed attempt. */
    public void release(String owner, String key) {
        jdbc.update("delete from idempotency_records where owner = ? and key_value = ?", owner, key);
    }

    public int purgeExpired() {
        return jdbc.update("delete from idempotency_records where expires_at < now()");
    }
}
