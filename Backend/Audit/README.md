# Audit service

Append-only, tamper-evident audit trail (ADR-006). Port `9007`, routed by the Gateway under `/api/v1/audit/**`.
Authentication is done by [CommonSecurity](../CommonSecurity/README.md).

## Endpoints

| Method | Path | Permission |
|---|---|---|
| POST | `/api/v1/audit/events` (201, `Location` header) | AUDIT_RECORD |
| GET | `/api/v1/audit/events` (filters: `entityType`, `entityId`, `actorId`, `action`, `sourceService`, `correlationId`, `from`, `to`) | AUDIT_VIEW |
| GET | `/api/v1/audit/events/{id}` | AUDIT_VIEW |
| GET | `/api/v1/audit/entities/{entityType}/{entityId}/trail` | AUDIT_VIEW |
| GET | `/api/v1/audit/verify` (optional `fromId`, `toId`) | AUDIT_VERIFY |

Permissions are seeded by Identity migration `V9__audit_permissions.sql` (ADMIN: all, AUDITOR: view and verify).
Swagger UI is on the Gateway (`audit-service` group).

## Design notes

- Records can be added and read, never changed: there is no update or delete endpoint, `AuditLog` is `@Immutable`, and
  triggers from `V2__tamper_evidence.sql` reject UPDATE, DELETE and TRUNCATE on `audit_logs` and `event_store`.
- Hash chain: `record_hash = SHA-256(prev_hash, actor, action, entity, canonical payload, ip, correlation id, source, time)`.
  The first record links to 64 zeros. `verify` recomputes the chain in keyset pages of 500 and reports the first record
  that was modified or whose link is broken. Payloads are stored as canonical JSON (sorted keys) so jsonb reformatting
  cannot change a hash.
- Concurrent appends: a transaction-scoped PostgreSQL advisory lock serialises "read chain head, append".
- Payload redaction: keys containing password, token, secret, authorization, national id, card number, cvv, pin, otp
  (at any depth) are stored as `***`.
- The audit trail is not branch scoped; only AUDITOR and ADMIN hold the read permissions.
- Indexes: `(created_at desc, id desc)` serves the default listing; entity, actor, correlation, source and action
  filters each have a matching index; a BRIN index covers time-range scans. Sorting is limited to a whitelist with an
  `id` tie-breaker.
- Ingestion is REST only. Kafka consumption of the outbox events of other services is planned; see
  [service-gaps](../docs/service-gaps.md).

## Run

Dev profile needs Postgres on `localhost:5434` (database `bank_audit`). Configuration lives in
`Banking-System-Application-config/audit`; the schema in `src/main/resources/db/migration` (mirrored in
`infra/db/migration/audit`).

```
./mvnw spring-boot:run
./mvnw verify      # AuditApiIntegrationTest uses Testcontainers (Docker required)
```
