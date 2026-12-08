# Backend Contract Standards

## Ownership
- Owner: Platform Contracts Team (single team)
- Module: `Backend/CommonsDTO`
- Artifact: `org.bank.common:dto`

## Scope
- Shared DTOs for synchronous APIs and async message payloads
- Shared error contracts (Problem-style response + field errors)
- Shared enums used across bounded contexts
- Bean validation annotations for contract-level constraints

## Exclusions
- No service business logic
- No persistence entities
- No Spring Boot runtime or application configuration

## Versioning
- Follow semantic versioning
- `MAJOR`: breaking field rename/removal/type change
- `MINOR`: additive backward-compatible fields/types
- `PATCH`: docs and non-contract internal fixes

## Account Contracts (since 1.1.0)
- Enums: `AccountStatus` (with `canTransitionTo`), `AccountType`
- Requests: `OpenAccountRequest`, `ChangeAccountStatusRequest` (mandatory `reason`), `ApplyBalanceSnapshotRequest` (Ledger to Account)
- Responses: `AccountResponse`, `AccountSummaryResponse`, `AccountBalanceResponse`, `AccountProductResponse`, `AccountStatusHistoryResponse`
- Money is `BigDecimal` with scale 2; currency is an uppercase ISO-4217 code

## Error Contract
- Canonical payload: `ApiErrorDetail` (`timestamp`, `status`, `error`, `code`, `message`, `path`, `correlationId`, `violations[]`)
- Field level validation: `violations` list of `FieldViolation(field, message)`
- Stable functional error code: `ErrorCode` enum, which also owns the HTTP status (`ErrorCode.httpStatus()`)
- Throw `BankException` subclasses (`ResourceNotFoundException`, `DuplicateResourceException`, `BusinessRuleException`, `AuthenticationFailedException`, `AccountLockedException`) from services; each service maps them in one `@RestControllerAdvice`
- Security failures (401/403) are written by `Backend/CommonSecurity` in the same shape

| ErrorCode | HTTP |
|---|---|
| BAD_REQUEST | 400 |
| UNAUTHENTICATED, INVALID_CREDENTIALS, INVALID_TOKEN, MFA_INVALID | 401 |
| ACCESS_DENIED, ACCOUNT_DISABLED | 403 |
| RESOURCE_NOT_FOUND | 404 |
| DUPLICATE_RESOURCE | 409 |
| VALIDATION_FAILED, BUSINESS_RULE_VIOLATION | 422 |
| ACCOUNT_LOCKED | 423 (`Retry-After` header when known) |
| INTERNAL_ERROR | 500 |

## Transaction Contracts
Package `org.bank.common.dto` (CommonsDTO 1.1.0, additive).
- Enums: `TransactionType` (TRANSFER, DEPOSIT, WITHDRAWAL, REVERSAL), `TransactionStatus` (DRAFT, PENDING_APPROVAL, APPROVED, POSTED, REJECTED, FAILED)
- Requests: `InternalTransferRequest`, `CashDepositRequest`, `CashWithdrawalRequest`, `TransactionDecisionRequest` (`reason`, used by approve/reject/reverse/retry)
- Responses: `TransactionResponse`, `TransactionSummaryResponse`, `TransactionStatusHistoryResponse`
- Header: `Idempotency-Key` (`[A-Za-z0-9._:~-]{8,128}`) is required on create/reverse. Same key + same body replays the original (200); same key + different body is 409.
- Status flow: `PENDING_APPROVAL -> APPROVED -> POSTED | FAILED`, `PENDING_APPROVAL -> REJECTED`, `FAILED -> (retry) -> POSTED`. Maker and checker must differ.
- Error code: `SERVICE_UNAVAILABLE` (503) when Account/Ledger is unreachable.
- Outbox events (topic `bank.transaction.v1`): `transaction.created`, `transaction.pending-approval`, `transaction.approved`, `transaction.rejected`, `transaction.posted`, `transaction.failed`.

## Approval Contracts
Package `org.bank.common.dto` (CommonsDTO 1.1.0, additive).
- Enums: `ApprovalStatus` (PENDING, APPROVED, REJECTED, CANCELLED), `ApprovalEntityType` (ACCOUNT, CUSTOMER, CUSTOMER_KYC, TRANSACTION, USER_ROLE), `ApprovalAction` (FREEZE, UNFREEZE, CLOSE, KYC_REVIEW, POST_TRANSACTION, REVERSE_TRANSACTION, ROLE_CHANGE)
- Requests: `CreateApprovalTaskRequest`, `DecideApprovalRequest` (`reason`, 5-500 characters, used by approve/reject/cancel), `UpdateApprovalPolicyRequest`
- Responses: `ApprovalTaskResponse`, `ApprovalTaskSummaryResponse`, `ApprovalPolicyResponse`
- Status flow: `PENDING -> APPROVED | REJECTED | CANCELLED`, all final. Maker and checker must differ; only the maker can cancel.
- Outbox events (topic `bank.approval.v1`): `approval.created`, `approval.approved`, `approval.rejected`, `approval.cancelled`; payload `ApprovalDecision` (approvalId, entityType, entityId, action, status, makerId, actorId, reason). The originating service applies or discards the operation from it.

## Audit Contracts
Package `org.bank.common.dto` (CommonsDTO 1.1.0, additive).
- Enum: `AuditActorType` (USER, SERVICE, SYSTEM)
- Request: `RecordAuditEventRequest` (`actorId`, `actorType`, `action` as a dotted lower-case name such as `account.status-changed`, `entityType`, `entityId`, `sourceService`, `payload`, `ipAddress`, `correlationId`)
- Responses: `AuditLogResponse` (includes `prevHash` and `recordHash`), `AuditChainVerificationResponse` (`valid`, `checkedRecords`, `firstBrokenId`, `reason`)
- Hash chain: `recordHash = SHA-256(prevHash, actor, action, entity, canonical payload, ip, correlationId, sourceService, createdAt)`; the first record links to 64 zeros. Records are never updated or deleted (database triggers reject it).
- Payload keys that look sensitive (password, token, secret, national id, card number, ...) are replaced by `***` before storage.
- Ingestion: REST (`POST /api/v1/audit/events`) and Kafka. The service subscribes to every `bank.*.v1` topic, appends one record per event (`actorType` SERVICE, `action` = event type, `entityType` = aggregate type, `entityId` = aggregate id, `sourceService` = `<service>-service`, payload plus `eventId`) and de-duplicates by `eventId` (`consumed_events`). Failures are retried three times, then parked on `<topic>.DLT`.

## Notification Contracts
Package `org.bank.common.dto` (CommonsDTO 1.1.0, additive).
- Enums: `NotificationChannel` (EMAIL, SMS, IN_APP; only EMAIL is delivered today), `NotificationStatus` (PENDING, SENT, FAILED, CANCELLED), `DeliveryAttemptStatus` (SUCCESS, FAILURE)
- Requests: `SendNotificationRequest` (`channel`, `templateCode` + `params`, or `subject` + `body`; `recipient`; `externalId` for idempotency), `CreateNotificationTemplateRequest`, `UpdateNotificationTemplateRequest` (`version` for optimistic locking)
- Responses: `NotificationResponse`, `NotificationSummaryResponse` (recipient masked), `NotificationAttemptResponse`, `NotificationTemplateResponse`
- Status flow: `PENDING -> SENT | FAILED | CANCELLED`; an operator can move `FAILED -> PENDING` (retry). Delivery is asynchronous with exponential backoff; `201` means queued.
- Templates use `{{name}}` placeholders (plain substitution, no template engine). A `sensitive` template (e.g. `MFA_CODE`) never exposes its message body through the API, and the body is erased after delivery or final failure.
- Seeded templates: `MFA_CODE`, `ACCOUNT_STATUS_CHANGED`, `APPROVAL_DECISION`, `TRANSACTION_POSTED`.
- Outbox events (topic `bank.notification.v1`): `notification.sent`, `notification.failed`; payload `Delivery` (notificationId, channel, templateCode, attempts). No recipient or content.
- Ingestion today is REST only (`POST /api/v1/notifications`); consuming other services' outbox events is planned (service-gaps N1).

## Events (Kafka)
Module `org.bank.common:messaging` (CommonsMessaging 1.0.0). Every service that writes `outbox_events` rows in its business transaction enables the relay with `bank.outbox.relay.enabled=true` and `bank.outbox.relay.topic`.

| Service | Topic | Event types |
|---------|-------|-------------|
| Account | `bank.account.v1` | `account.opened`, `account.status-changed` |
| Customer | `bank.customer.v1` | `customer.registered`, `customer.status-changed`, `customer.kyc-submitted`, `customer.kyc-reviewed`, `branch.created`, `branch.updated` |
| Approval | `bank.approval.v1` | `approval.created`, `approval.approved`, `approval.rejected`, `approval.cancelled` |
| Ledger | `bank.ledger.v1` | `ledger.batch-posted`, `ledger.balance-updated` |
| Transaction | `bank.transaction.v1` | `transaction.*` (see above) |
| Notification | `bank.notification.v1` | `notification.sent`, `notification.failed` |
| Identity | `bank.identity.v1` | `identity.login-*`, `identity.user-status-changed` |
| Identity (MFA) | `bank.identity.mfa.v1` | `identity.mfa-code-issued` (payload `userId`, `email`, `code`, `minutes`, `expiresAt`) |

The MFA topic is the one exception to "no secrets in payloads": it carries a one-time code to Notification only. Its rows are routed by aggregate type `MFA` (`bank.outbox.relay.topics`), the outbox payload is overwritten with `{}` after the broker ack (`ephemeral-aggregates`), the topic and its DLT keep records for 10 minutes, and Audit must not subscribe to it.

Notification mails customer-facing events to the email read from `GET /internal/v1/customers/{id}/contact` (permission `CUSTOMER_CONTACT_LOOKUP`, service client `notification-service`): `account.opened`, `account.status-changed`, `customer.status-changed`, `customer.kyc-reviewed`. Ops alerts go to the operations mailbox: `approval.approved|rejected|expired`, `transaction.posted|failed`. Dead-lettered records increment `bank.notification.events.dead_lettered`.

Suggested Prometheus alert (the repo ships no rule files; add this where Prometheus is configured):

```yaml
- alert: NotificationEventDeadLettered
  expr: increase(bank_notification_events_dead_lettered_total[15m]) > 0
  labels: { severity: warning }
  annotations:
    summary: "Events were dead-lettered on {{ $labels.topic }}; inspect <topic>.DLT"
```

- Message value is the JSON `EventEnvelope`: `eventId` (the outbox row id, stable across redeliveries), `eventType`, `aggregateType`, `aggregateId`, `occurredAt`, `correlationId`, `schemaVersion` (1), `payload` (the event payload described per service).
- Record key is `aggregateId`, so events of one aggregate are ordered within a partition. Headers: `event-type`, `correlation-id`.
- Correlation ids in logs: the Gateway accepts a valid `X-Correlation-Id` or generates one, forwards it and echoes it. Every log line prints it as `[id]`. Consumers set it from the `correlation-id` header while handling a record, and the Notification delivery worker uses the id stored with the notification, so one id can be grepped across all services.
- Delivery is at-least-once: the relay marks a row published only after the broker acknowledges it, and stops a batch at the first failure. Consumers must de-duplicate on `eventId`.
- Dead letters go to `<topic>.DLT`. Payloads carry no secrets or full personal data (same rule as the audit payload).
- Adding a field is compatible; renaming or removing one requires a new `schemaVersion` and topic version (`.v2`).
- Consumers today: Audit (all topics incl. `bank.identity.v1`, de-duplicated by `eventId`); Notification (`bank.approval.v1`, `bank.transaction.v1`: `approval.approved` / `approval.rejected` / `transaction.posted` become alerts to the operations mailbox, de-duplicated through `externalId = evt:<eventId>`; other events are ignored); Account (`bank.ledger.v1`: `ledger.balance-updated` is applied as an `ApplyBalanceSnapshotRequest`, de-duplicated by `balanceVersion`; other Ledger events are ignored; `bank.approval.v1`: `approval.approved` / `approval.rejected` / `approval.cancelled` settle a pending freeze/unfreeze/close, only a PENDING `account_status_requests` row is acted on). With `bank.account.approval.enabled=true`, `POST /api/v1/accounts/{id}/freeze|unfreeze|close` return 202 (unchanged account body plus `X-Approval-Task-Id`) instead of 200. Transaction also consumes `bank.approval.v1` when `bank.transaction.approval.enabled=true`: `approval.approved` posts the PENDING_APPROVAL transaction linked by `transactions.approval_task_id`, `approval.rejected` / `approval.cancelled` close it as REJECTED; the local `approve` / `reject` endpoints then return 422.

## Service Authentication
Services call each other with their own identity, not a forwarded staff token (except Account lookups, where the caller's token is forwarded so branch scoping holds).
- Endpoint: `POST /internal/v1/auth/token` on Identity (`{clientId, clientSecret}`), not routed by the Gateway.
- Token: role `SERVICE`, username `svc:<clientId>`, 5 minute TTL, no `branch` claim; permissions come from the client's configured list (`bank.identity.service-clients`).
- Clients today: `transaction-service` (`LEDGER_POST`), `identity-service` (`NOTIFICATION_SEND`, for MFA delivery).
- Client side: `ServiceTokenProvider` / `ServiceTokenInterceptor` in CommonSecurity (cached, renewed 30 s before expiry).
- Config: `SVC_TRANSACTION_SECRET_HASH`, `SVC_IDENTITY_SECRET_HASH`, `SVC_ACCOUNT_SECRET_HASH` (bcrypt, Identity) and `SVC_TRANSACTION_SECRET`, `SVC_IDENTITY_SECRET`, `SVC_ACCOUNT_SECRET` (callers). Prod has no defaults, so startup fails if they are missing.
- Customer lookup: `GET /internal/v1/customers/{id}/eligibility` (permission `CUSTOMER_LOOKUP`, held by `account-service`; not routed by the Gateway) returns status, KYC status and branch. Account calls it before opening an account (`bank.account.customer-check.enabled`).
- Record facts (AP6): `GET /internal/v1/accounts/{id}/facts` (`ACCOUNT_LOOKUP`) and `GET /internal/v1/transactions/{id}/facts` (`TRANSACTION_LOOKUP`), held by `approval-service` (`SVC_APPROVAL_SECRET`, `SVC_APPROVAL_SECRET_HASH`). Approval compares branch, amount and currency before opening a task (`bank.approval.verify-facts.enabled`).
- Gateway edge: Redis rate limit per IP (stricter on `/api/v1/auth/**`) and security headers on every response.

## Security Library
- Module: `Backend/CommonSecurity`, artifact `org.bank.common:security` (see its README)
- Depends on `org.bank.common:dto`; DTOs stay free of Spring Security

## Local Publishing (Option A)
Build order matters: `CommonsDTO` first, then `CommonSecurity`, then services.
```bash
cd Backend\CommonsDTO && mvnw.cmd clean install
cd Backend\CommonSecurity && mvnw.cmd clean install
```

## Consumer Workflow
1. Publish contracts locally (`mvnw.cmd clean install`)
2. Add dependency to service `pom.xml`
3. Use explicit version pinning in each service
4. Run service tests after contract updates

