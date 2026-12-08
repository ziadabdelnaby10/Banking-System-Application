# Notification service

Templated email notifications with asynchronous delivery, retries and a delivery history (ADR-007). Port `9008`,
routed by the Gateway under `/api/v1/notifications/**` and `/api/v1/notification-templates/**`.
Authentication is done by [CommonSecurity](../CommonSecurity/README.md).

## Endpoints

| Method | Path | Permission |
|---|---|---|
| POST | `/api/v1/notifications` (201 queued, `Location` header; 200 when `externalId` was already used) | NOTIFICATION_SEND |
| GET | `/api/v1/notifications` (filters: `status`, `channel`, `recipient`, `templateCode`, `correlationId`, `from`, `to`) | NOTIFICATION_VIEW |
| GET | `/api/v1/notifications/{id}`, `/api/v1/notifications/{id}/attempts` | NOTIFICATION_VIEW |
| POST | `/api/v1/notifications/{id}/retry` (FAILED only), `/api/v1/notifications/{id}/cancel` (PENDING only) | NOTIFICATION_RETRY |
| GET | `/api/v1/notification-templates`, `/api/v1/notification-templates/{code}` | NOTIFICATION_VIEW |
| POST | `/api/v1/notification-templates` (201, 409 on duplicate code) | NOTIFICATION_TEMPLATE_MANAGE |
| PUT | `/api/v1/notification-templates/{code}` (send `version`; 409 on a stale one) | NOTIFICATION_TEMPLATE_MANAGE |

Permissions are seeded by Identity migration `V10__notification_permissions.sql` (ADMIN: all; MANAGER: send, view,
retry; TELLER: send; AUDITOR: view). Swagger UI is on the Gateway (`notification-service` group).

## How delivery works

1. `POST /notifications` validates the request, renders the template (or takes the given subject and body) and stores
   the notification as `PENDING`. A `201` means queued, not delivered.
2. A scheduled worker (`DeliveryProcessor`, every 5 s) leases a batch with `FOR UPDATE SKIP LOCKED`, sends each
   message without holding a transaction, then records the attempt and the new state in a short transaction per
   message. Several instances can run side by side; a worker that dies loses its lease and the message is retried
   (at-least-once).
3. A failed attempt keeps the notification `PENDING` and schedules the next try with exponential backoff
   (30 s, 60 s, 120 s, ... up to 1 h). After `max-attempts` (default 5), or on a permanent error, it becomes `FAILED`.
   An operator can then call `retry`.
4. State changes write `notification.sent` / `notification.failed` outbox rows (ADR-006). No relay publishes them yet.

## Design notes

- Clean layers: controllers (validation, permissions, Swagger) -> services (rules) -> repositories; the channel is a
  port (`NotificationChannelSender`), so adding SMS or a provider API means adding an implementation. MapStruct
  mappers, UUIDv7 ids, no JPA associations (no N+1), `@Version` on mutable rows.
- Templates use `{{name}}` placeholders with plain single-pass substitution (no template engine, so no template
  injection). A missing parameter is a 422. Subjects are collapsed to one line so a value cannot add mail headers.
- Sensitive templates (`MFA_CODE`): the API never returns the body, and the stored body is erased after delivery or
  final failure.
- Recipients are validated, stored lower-case, and masked in every response (`j***@example.com`).
- Idempotency: `externalId` is unique; a repeat returns the first notification.
- Indexes: a partial index on `next_attempt_at` for `PENDING` rows serves the worker; `(created_at desc, id desc)`,
  `(status, created_at desc, id desc)` and `(recipient, created_at desc)` serve the search; a partial unique index
  serves idempotency. Sorting is limited to a whitelist with an `id` tie-breaker.
- Seeded templates: `MFA_CODE`, `ACCOUNT_STATUS_CHANGED`, `APPROVAL_DECISION`, `TRANSACTION_POSTED`.
- Ingestion is REST only. Consuming outbox events and wiring Identity MFA are open; see
  [service-gaps](../docs/service-gaps.md) (section 4e).

## Run

Dev profile needs Postgres on `localhost:5434` (database `bank_notification`) and MailHog (`docker compose up mailhog`:
SMTP `1025`, read mail at http://localhost:8025). Configuration lives in
`Banking-System-Application-config/notification` (`bank.notification.*` for retry and worker settings, `spring.mail.*`
for SMTP); the schema in `src/main/resources/db/migration` (mirrored in `infra/db/migration/notification`).

```bash
./mvnw -B -ntp verify   # unit tests + Testcontainers integration tests (needs Docker)
```

Build `CommonsDTO` and `CommonSecurity` first (`mvnw install`). Postman: `docs/postman/notification.postman_collection.json`.
