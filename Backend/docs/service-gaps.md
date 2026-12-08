# Service Gap Register: Identity, Customer, Account

Missing or deferred work for the three services built so far (plus the shared modules and infra they depend on).
Revisit this list each time a new microservice lands; the "Unblocked by" column says which one closes each gap.

Severity: **High** blocks a production-grade flow or breaks the pipeline. **Medium** is a functional or hardening gap.
**Low** is polish.

Last reviewed: 2026-11-29.

---

## 1. Cross-cutting gaps

| # | Gap | Severity | Evidence | Unblocked by |
|---|-----|----------|----------|--------------|
| X1 | **CLOSED:** the event chain is proven on the compose cluster. CommonsMessaging publishes `outbox_events` rows of Identity, Account, Customer, Approval, Ledger, Transaction and Notification (at-least-once); Identity's MFA rows go to `bank.identity.mfa.v1` and are scrubbed after the ack. Audit, Notification, Account and Transaction consume. Customer events are consumed by Audit and Notification. A smoke run (`Backend/infra/smoke/smoke.py`) of customer -> account -> deposit gave balance 500 on Account, one Notification SENT and no `.DLT` records. | Low | `CommonsMessaging/.../OutboxRelay.java`; `Audit`, `Notification`, `Account` `.../messaging/` | None | CommonsMessaging publishes `outbox_events` rows of Account, Customer, Approval, Ledger, Transaction and Notification to Kafka (at-least-once). Audit, Notification and Account consume. A smoke run (`Backend/infra/smoke/smoke.py`) of customer -> account -> deposit gave: balance 500 on Account (via `ledger.balance-updated`), 22 events recorded by Audit, one Notification SENT and one MailHog message, and no records on any `.DLT` topic. Identity has no outbox (I2). Customer events have no consumer. | Low | `CommonsMessaging/.../OutboxRelay.java`; `Audit`, `Notification`, `Account` `.../messaging/` | I2 |
| X2 | **Event contract defined, minimal.** Topics, envelope, ordering, dedupe, DLT and the MFA topic are in `docs/contracts.md` ("Events"). Notification counts dead letters (`bank.notification.events.dead_lettered`). No schema registry, payload schemas are not machine-validated, and there is no replay tool or alert rule on the counter. | Low | `docs/contracts.md` | Schema registry or JSON Schema checks; DLT alerting |
| X3 | **CLOSED (Gateway):** Redis `RequestRateLimiter` (50/s burst 100 per IP; 2/s burst 10 on `/api/v1/auth/**`), verified 429 on compose. Fails open if Redis is down. **Original:** No rate limiting anywhere. HLD promises it at the Gateway and on login; Redis is only a compose container. Account lockout exists in Identity, but there is no request throttling. | High | `docs/hld.md` lines 20, 82, 126, 145; no limiter/bucket code in Identity, Gateway, CommonSecurity | Gateway `RequestRateLimiter` (Redis) plus a stricter limit on `/api/v1/auth/**` |
| X4 | **CLOSED (Identity, Customer, Account, Approval):** CommonSecurity `IdempotencyFilter` (`bank.idempotency.enabled`, table `idempotency_records`, migrations Identity V13, Customer V3, Account V4, Approval V3). A POST with `Idempotency-Key` stores its 2xx response per caller; a retry replays it (`Idempotent-Replayed: true`), a different body gets 422, a request still running gets 409, a failed first attempt frees the key. `/api/v1/auth/**` and `/internal/**` are excluded so tokens are never stored. Transaction keeps its own table. **Original:** No `Idempotency-Key` header support on create endpoints. | High | `CommonSecurity/.../idempotency/`; `AccountIdempotencyIntegrationTest` | Expired rows are purged hourly by `IdempotencyPurger` (`bank.idempotency.purge-interval`) |
| X5 | **Closed.** `Backend/Dockerfile` is one parameterised build (`MODULE`, `PORT`, `HEALTH_PATH`; context `Backend/`): installs the three shared libraries, packages the module, runs as non-root on a JRE alpine image with a health check. `cd.yml` publishes one image per module (`ghcr.io/<repo>/<module>`). Verified locally with `docker build` for all 11 modules through compose. | Closed | `Backend/Dockerfile`; `.github/workflows/cd.yml` | None (`ci.yml` has a `docker-build` job) |
| X6 | **Closed.** `docker compose --profile apps up -d --build` starts Config (native profile, reading `Banking-System-Application-config` from disk), Discovery, Identity, Gateway and the seven business services against the shared Postgres (one DB per service) and the Kafka cluster. All 11 become healthy. Caveats: a `Backend/.env` whose `POSTGRES_USER`/`POSTGRES_PASSWORD` differ from the ones the Postgres volume was created with breaks DB logins (reset the volume or align the values); startup takes about 90 s per service on a laptop; the first Transaction -> Ledger call after startup can exceed the 5 s read timeout and the transaction ends FAILED (X13). | Closed | `Backend/docker-compose.yml` | X13 |
| X7 | **Metrics, business metrics and correlation ids in logs closed; spans open.** Every log line carries `[correlationId]` (shared logback pattern); the Gateway logs one access line per request, and Kafka consumers restore the id from the `correlation-id` record header (`EventLogContext`). Every service has `micrometer-registry-prometheus`, and the dev/prod configs expose `/actuator/prometheus` (public like health, so keep it off the Gateway, which does not route `/actuator`, and reachable only from the internal network). Audit adds the `audit.integrity.broken` gauge. Business metrics: `bank.outbox.pending` and `bank.outbox.oldest.age` (seconds; every service with the relay on), `bank.approval.decisions{event,policy}`, `bank.ledger.batches.posted` and `bank.ledger.entries.posted` (tag `source`), `bank.notification.events.dead_lettered{topic}`. Counters are incremented inside the transaction, so a rolled-back request can be counted. Still missing: distributed tracing (OpenTelemetry, needs a collector decision) and the Gateway's own metrics. | Medium | `Banking-System-Application-config/*/*-service-*.yml`; `CommonsMessaging/.../OutboxMetrics.java` | OTel tracing, custom counters, Gateway registry |
| X8 | **CLOSED (logs):** CommonSecurity `logback-spring.xml` + `SensitiveDataMasker` mask bearer tokens, JWTs, password/secret/otp key-values, national ids and card numbers in every service log message. Error payloads were already generic. **Original:** No PII redaction in logs/error payloads.** API responses mask national id, but log statements and error handlers are not redacted. | Medium | `Customer/.../mapper/CustomerMapper.java` (masking is response-only); no log masking config | Logback converter or structured-logging redaction |
| X9 | **CLOSED (Gateway):** `SecurityHeadersWebFilter` sets nosniff, frame DENY, referrer, permissions, HSTS, API CSP, no-store. **Original:** No security response headers. HSTS, CSP, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy` are not configured on Gateway or services. | Medium | No header configuration in Gateway or CommonSecurity | Gateway default-filters / Spring Security headers (see OWASP guide H1-H7) |
| X10 | **CI coverage limited to built modules.** Matrix has CommonsDTO, CommonSecurity, Config, Discovery, Gateway, Identity, Customer, Account, Ledger, Transaction, Approval, Audit. Migrations for Reporting exist but are never validated. | Low | `.github/workflows/ci.yml`; `infra/db/migration/*` | Add each service to the matrix when created |
| X11 | **PARTLY CLOSED:** `Backend/infra/smoke/contract.py` logs in as seeded users through the Gateway and checks 12 allow/deny outcomes across Customer, Account, Transaction, Approval, Audit and Identity (live stack, not in CI). **Original:** No cross-service contract test.** Nothing proves a JWT issued by Identity is accepted by Customer/Account with the expected claims (roles, permissions, branch). | Medium | Identity tests cover Identity only; Customer/Account use `TestIdentity`/test JWTs | Pact-style or integration test that boots Identity and calls Customer/Account |
| X12 | **CLOSED:** `Backend/CommonsBom` (`org.bank.common:bom:1.2.0`) manages `dto`, `security` and `messaging`; services import it and declare them without a version. The three libraries are all 1.2.0 (a parent POM was not possible: every module already has `spring-boot-starter-parent`). A bump is the BOM version plus one import line per service. Install order: CommonsDTO, CommonSecurity, CommonsMessaging, then the BOM (`cd CommonsDTO && ./mvnw -f ../CommonsBom/pom.xml install`); the Dockerfile and `ci.yml` do this. **Original:** Shared module versions are hard-coded per service. (`dto` / `security` `1.1.0` in each `pom.xml`). A bump must be made in six poms and the CI install step. | Low | `Identity/Customer/Account/Gateway/CommonSecurity/pom.xml` | Aggregator or parent pom / BOM in `Backend/` (also fixes X5 and lets CI use `-pl <module> -am`) |
| X13 | **CLOSED:** one retry in `RestLedgerGateway` (Ledger is idempotent on batchRef), read timeout 10s. **Original:** Cold-start timeout on the first Transaction -> Ledger call.** Found by the compose smoke run: the first deposit after startup failed with `Ledger service is temporarily unavailable` (5 s read timeout, JIT cold Ledger), later ones posted. A FAILED transaction can be retried, but nothing retries it automatically. | Medium | `Transaction/.../ClientsConfiguration.java`; `transaction-service-dev.yml` (`clients.ledger.read-timeout`) | Raise the timeout or add a bounded retry; warm up in the smoke script |

---

## 2. Identity

| # | Gap | Severity | Evidence | Unblocked by |
|---|-----|----------|----------|--------------|
| I1 | **CLOSED:** Identity publishes `identity.mfa-code-issued` to `bank.identity.mfa.v1` (`bank.identity.mfa.notification.enabled`) and Notification mails the code; it is no longer a REST call. Delivery is asynchronous, so a user may wait seconds for the code. **Original:** Production MFA delivery. MFA codes are only logged in dev/test; production delivery fails closed. The Notification service is built (`MFA_CODE` template, sensitive), but Identity does not call it yet: MFA runs before the user has a token, so Identity needs service credentials (N2). | High (for prod) | `Identity/README.md` line 68; `LoggingEmailMfaCodeDelivery` | Notification service is built; wire Identity (N2) |
| I2 | **CLOSED:** Identity V12 outbox; `LoginAttemptRecorder` and `changeUserStatus` emit `identity.login-*` and `identity.user-status-changed` on `bank.identity.v1`; Audit consumes them (verified live). Role assignment is not yet emitted. **Original:** No outbox / domain events.** Login success/failure, lockout, role and status changes are recorded only in local tables (`LoginAttemptRecorder`), not emitted as events. | Medium | `Identity/.../service/LoginAttemptRecorder.java`; no outbox table in Identity migrations | X1 + Audit service |
| I3 | **Closed for per-type deciding.** V8 adds `APPROVAL_VIEW/CREATE/DECIDE/POLICY_MANAGE`, V9 adds `AUDIT_RECORD/VIEW/VERIFY`, V14 adds `APPROVAL_DECIDE_<ENTITY_TYPE>` (granted to ADMIN and MANAGER) and the `*_LOOKUP` permissions are service-client only. | Low | `Identity/.../V14__approval_decide_per_type_permissions.sql` | Amount tiers and delegation (AP4) |
| I4 | **CLOSED via X3.** Rate limiting on auth endpoints (see X3). Lockout exists after repeated failures, but there is no per-IP throttle on `/auth/login`, `/auth/refresh`, `/auth/mfa/verify`. | High | `IdentityApiIntegrationTest` covers lockout only | X3 |
| I5 | **Dev seed lives in two places.** `R__dev_seed_passwords.sql` is now on the classpath (`Identity/src/main/resources/db/migration-dev`) and mirrored in `infra/db/migration/identity/migration-dev`. They can drift. | Low | Both paths exist | Single source: keep service copy canonical, or generate the infra copy in CI |
| I6 | **Integration test uses hard-coded role id `[1]`** for the "teller cannot create users" case. Fragile if seed ids change. | Low | `IdentityApiIntegrationTest.tellerCannotCreateUsers` | Look the role id up by name like the admin test does |

---

## 3. Customer

| # | Gap | Severity | Evidence | Unblocked by |
|---|-----|----------|----------|--------------|
| C1 | **CLOSED:** the dev profile loads the seed (`customer-service-dev.yml` sets `spring.flyway.locations`) and `crossBranchRolesSeeEveryBranch` passes (Customer suite green, 68 tests). There is still no `HQ` branch in the seed. **Original:** Dev seed was not loaded in dev. The classpath already has `db/migration-dev/V2__seed_test_branches.sql` (branches `BR001`, `BR002`, used by the tests), but the dev profile did not load that location. | Medium | `Customer/src/main/resources/db/migration-dev`; `Banking-System-Application-config/customer/customer-service-dev.yml` | Investigate the cross-branch search failure |
| C2 | **Seed has branches only**, no sample customers or KYC records for manual/Postman testing. | Low | `R__dev_seed_branches.sql` | Add dev-only sample data |
| C3 | **CLOSED (X1):** the outbox is relayed to `bank.customer.v1`. Customer also holds a required email and optional phone (V4), exposed masked and through `GET /internal/v1/customers/{id}/contact`. **Original:** Outbox not published (X1). | High | `Customer/README.md` ("No publisher yet") | X1 |
| C4 | **CLOSED by design:** KYC review is already two-person inside Customer (`KycRecord` refuses a reviewer equal to the submitter, a reason is mandatory, decided records are immutable, `KYC_REVIEW` permission). Routing it through Approval would duplicate that check, so it stays local; the `KYC_REVIEW` policy remains seeded for a future change. **Original:** Reviews apply directly; ADR-005 routing through Approval is not wired. | Medium | `Customer/.../service/implementation/KycServiceImpl.java`; `docs/adr/ADR-005-*` | None; revisit if a central inbox for KYC is wanted |
| C5 | **No audit trail beyond local state.** Changes are not forwarded to a central, append-only audit store. | Medium | No Audit integration; `infra/db/migration/audit` schema unused | X1 + Audit service |
| C6 | **No customer -> accounts view.** Account holders can be looked up only by calling Account with `customerId`; Customer does not aggregate. | Low | No Customer endpoint for accounts; Account search filters | Decide: Account `customerId` filter (already) vs. a BFF/aggregate endpoint in the frontend |
| C7 | **CLOSED:** `CustomerApiIntegrationTest.QueryCounts` asserts fixed query counts for list (select + count whatever the page size), detail and KYC review. **Original:** Statement-count / performance tests. Account asserts query counts; Customer has no equivalent N+1 guard. | Low | Account `AccountApiIntegrationTest` vs. `CustomerApiIntegrationTest` | Add query-count assertions to list/search tests |

---

## 4. Account

| # | Gap | Severity | Evidence | Unblocked by |
|---|-----|----------|----------|--------------|
| A1 | **Balance consumer built; not yet seen against a live Ledger.** Account consumes `ledger.balance-updated` from `bank.ledger.v1` and applies it (stale and duplicate versions ignored); tested on a real Kafka. Failures retry three times, then go to `bank.ledger.v1.DLT`, which nothing monitors. A snapshot for an unknown account is dead-lettered, not retried forever. | Medium | `Account/.../messaging/LedgerBalanceEventConsumer.java` | Compose smoke run with Ledger (X5, X6); DLT monitoring |
| A2 | **CLOSED (flag `bank.account.approval.enabled`, on in dev/prod config):** freeze/unfreeze/close submit an Approval task (policies `ACCOUNT_FREEZE`, `ACCOUNT_CLOSE`), return 202 with `X-Approval-Task-Id`, and apply only on `approval.approved` (consumer on `bank.approval.v1`, idempotent through the PENDING state of `account_status_requests`). The caller's JWT is forwarded so the maker is the real user; Approval refuses self-approval (verified live, `infra/smoke/approval_flow.py`). **Known limitation (closed):** a retry after a lost submit response adopts the maker's own pending Approval task (`ApprovalGateway.findPendingTask`); a pending task of another user still gives 409. **Original:** Freeze/unfreeze/close apply immediately; the approval seam in `changeStatus` is unwired. | High | `Account/.../service/AccountStatusWorkflow.java`; `docs/adr/ADR-005-*` | Orphan task: look up the existing pending task on 409 |
| A3 | **Closed (flag-gated).** Account opening now calls `GET /internal/v1/customers/{id}/eligibility` (service token, `CUSTOMER_LOOKUP`, circuit breaker + retry) and refuses unknown, non-ACTIVE, other-branch or (when `require-kyc`) non-VERIFIED customers. Enabled via `bank.account.customer-check.enabled`; `require-kyc` is off in dev so the smoke scripts keep working. | Low | `CustomerEligibility`, `RestCustomerGateway`, `InternalCustomerController` | Eventually an event-fed read model if the lookup becomes a bottleneck |
| A4 | **CLOSED (X1):** relayed to `bank.account.v1`; status-change events carry `customerId`. **Original:** Outbox not published (X1). | High | `Account/README.md` ("no publisher yet") | X1 |
| A5 | **Business features absent:** holds distinct from `FROZEN`, per-account limits (daily/txn), joint holders. Schema has one `customer_id` and a status only. | Medium | `Account/.../db/migration/V1__init_schema.sql` | Product decisions + Transaction service for limits |
| A6 | **No dev seed** for accounts; only products are seeded (V2). | Low | `V2__seed_products.sql`; no `migration-dev` | Add dev-only sample accounts tied to seeded customers (C2) |
| A7 | **No `ci` / prod profile files.** CI sets `SPRING_PROFILES_ACTIVE=ci`, but there is no `application-ci.yml`; behaviour depends on Config Server being disabled via test config. | Low | `.github/workflows/ci.yml`; `Account/src/main/resources` has only `application.yml` | Confirm the `ci` profile is intentional; add a profile file or drop the variable |
| A8 | **Not in docker-compose or per-service CD** (X5, X6). | Medium | `Backend/docker-compose.yml` | X5, X6 |
| A9 | **CLOSED:** `docs/api-documentation.md` has an Account section (endpoints, permissions, filters, approval 202 behaviour) written from `AccountController`; the Postman collection sends an `Idempotency-Key` on open and saves `approvalTaskId` from 202 responses. Not regenerated from a running `/v3/api-docs`. **Original:** Docs not verified against latest endpoints. `docs/api-documentation.md` has structure but no per-endpoint reference for Account; Postman collection may lag. | Medium | `docs/api-documentation.md`, `docs/postman/` | Regenerate from `/v3/api-docs` and re-run the collection |
| A10 | **CLOSED:** `AccountApprovalIntegrationTest` (7 tests), `LedgerBalanceEventConsumerIntegrationTest` (stale and out-of-order snapshots ignored) and `ApprovalDecisionConsumerIntegrationTest` (Kafka: approved freeze applied once and redelivery harmless, outbox row carries `fromStatus`, `toStatus` and `customerId`, a malformed message does not block the next decision, rejected leaves the account alone). **Original:** Approval path now covered. Still missing: stale/duplicate balance snapshot, outbox row contents per event, and a Kafka-level test of `ApprovalDecisionConsumer`. | Medium | `Account/src/test/java/...` | Add with A1 |

---

## 4b. Transaction (built, port 9005)

| # | Gap | Severity | Evidence | Unblocked by |
|---|-----|----------|----------|--------------|
| T1 | **CLOSED:** Transaction uses a client-credentials service token; Identity V11 removes teller `LEDGER_POST`. **Original:** Teller holds `LEDGER_POST` (security trade-off, S1).** The caller's JWT is forwarded to Ledger/Account, so tellers need LEDGER_POST (Identity V7). | High | `Identity/.../V7__transaction_permissions.sql`; `ForwardCallerInterceptor` | Service-to-service credentials (client-credentials token) with a dedicated posting role |
| T2 | **CLOSED (flag `bank.transaction.approval.enabled`, on in dev/prod config):** a transaction at or above the threshold, and every reversal, is submitted to Approval (`HIGH_VALUE_TRANSFER`, `TRANSACTION_REVERSAL`; deposits and withdrawals over the threshold also use `HIGH_VALUE_TRANSFER`), stays PENDING_APPROVAL, and is posted to the Ledger only on `approval.approved` (consumer on `bank.approval.v1`, idempotent: only PENDING_APPROVAL changes, an APPROVED row is re-posted safely). The local `approve`/`reject` endpoints return 422 while the flag is on. If the task cannot be created the transaction is closed as REJECTED. Verified live (`infra/smoke/approval_flow.py`). **Known limitations:** a replay of the idempotency key after a failed submit returns the REJECTED transaction, so the client must use a new key. The response now carries `approvalTaskId`. **Original:** Approve/reject live in Transaction. | Medium | `Transaction/.../service/TransactionApprovalFlow.java` | Add `approvalTaskId` to `TransactionResponse` |
| T3 | **Closed for Ledger and Account gateways.** `ClientResilience` (Resilience4j circuit breaker + retry in CommonSecurity) wraps both. The Approval gateway is deliberately not retried (a repeated submit would be refused as a duplicate). | Low | `RestLedgerGateway`, `RestAccountGateway` | None |
| T4 | **CLOSED:** `StuckTransactionRecovery` re-posts transactions APPROVED for longer than `bank.transaction.recovery.stuck-after` (2 min, every 30 s, batch 20); safe because the Ledger deduplicates on the reference. **Original:** No saga/compensation for a crash between the Ledger post and the status update. | Medium | `Transaction/.../service/StuckTransactionRecovery.java` | None |
| T5 | **CLOSED (X1):** relayed to `bank.transaction.v1`; `transaction.failed` now alerts ops. **Original:** Outbox events never relayed (see X1/X2). | High | `OutboxRecorder` | Outbox relay + event contract |
| T6 | **PARTLY CLOSED:** the daily-limit check takes a per-account advisory lock inside the submit transaction, so concurrent debits cannot exceed the limit (8 parallel requests: exactly 5 pass). Limits remain single-currency and global; no per-account/product limits. | Low | `TransactionLimitPolicy` | Per-account limit store |
| T7 | **No AML/risk screening.** | Medium | - | Risk/AML integration |
| T8 | **Inter-branch transfers:** destination lookup is branch-scoped by the forwarded JWT. | Low | `RestAccountGateway` | Internal account lookup endpoint |
| T9 | **No Dockerfile/compose entry/CD** (X5/X6). | Medium | `Backend/Dockerfile` | Per-service image build |
| T10 | **CLOSED:** `StuckTransactionRecovery.purgeExpiredKeys` runs hourly. | Low | `StuckTransactionRecovery` | None |
| T11 | **No cross-service contract test** against real Account/Ledger (gateways are mocked). | Medium | `TransactionApiIntegrationTest` | X11 |
| T12 | **CLOSED:** the shared libraries are 1.2.0 (X12). **Original:** Transaction DTOs added to CommonsDTO 1.1.0 without a version bump. | Low | X12 | Bump to 1.2.0 when versioning is centralised |

---

## 4c. Approval (built, port 9006)

The service stores tasks, decisions and policies and writes `approval.*` outbox events. No other service uses it yet.

| # | Gap | Severity | Evidence | Unblocked by |
|---|-----|----------|----------|--------------|
| AP1 | **CLOSED:** Account (A2) and Transaction (T2) submit tasks and apply decisions from `bank.approval.v1`; Customer KYC (C4) keeps its own two-person check by design. | High | `Account/.../AccountStatusWorkflow.java`; `Transaction/.../TransactionApprovalFlow.java` | None |
| AP2 | **CLOSED (X1):** decisions are relayed to `bank.approval.v1` and consumed by Audit, Account, Transaction and Notification; `approval.expired` alerts ops. **Original:** Decisions are not delivered. Outbox rows are written but never relayed; there is no consumer and no Audit trail of decisions (X1, X2, C5). | High | `Approval/.../service/OutboxRecorder.java`; `docs/contracts.md` | X1 relay + X2 topic and payload contract |
| AP3 | **Expiry closed; escalation open.** A scheduled `ApprovalExpiry` job closes PENDING tasks older than `bank.approval.expiry.after` (default 72h) as `EXPIRED` and emits `approval.expired`, which Account (request cancelled) and Transaction (closed as rejected) already handle. No reminders or reassignment, and Notification does not yet announce expiry. | Low | `ApprovalExpiry`, Approval V4 | Reminder and escalation to a second approver; Notification template for `approval.expired` |
| AP4 | **Per-type authority closed (flag-gated); tiers open.** With `bank.approval.per-type-decide.enabled`, deciding also needs `APPROVAL_DECIDE_<ENTITY_TYPE>`. Still missing: amount tiers, multi-level (four-eyes plus) approval and delegation. | Medium | `DecisionAuthority` | Policy columns for approver tiers |
| AP5 | **Partly closed:** task creation honours `Idempotency-Key` (X4); there is still no rate limit on the endpoint. | Low | `ApprovalController.create` | X3 per-route limit |
| AP6 | **Closed for ACCOUNT and TRANSACTION (flag-gated).** With `bank.approval.verify-facts.enabled`, Approval fetches the record from its owner (`/internal/v1/{accounts,transactions}/{id}/facts`, service token, circuit breaker) and refuses an unknown record or a mismatched branch, amount or currency. CUSTOMER, CUSTOMER_KYC and USER_ROLE are not checked yet. | Low | `RecordFactsVerifier`, `RestRecordFactsGateway` | Facts endpoints in Customer and Identity |
| AP7 | **History closed; maker-checker open.** Every policy edit writes before/after values and the actor to `approval_policy_history` (V5), readable at `GET /api/v1/approvals/policies/{code}/history` (`APPROVAL_POLICY_MANAGE`). Policy edits still take effect immediately without a second approver, and are not sent to the Audit service. | Low | `PolicyHistory`, `ApprovalPolicyServiceImpl.update` | Approval task for policy edits; publish an audit event |
| AP8 | **Not in docker-compose or per-service CD** (X5, X6), and the shared DTOs were added to CommonsDTO 1.1.0 without a version bump (T12, X12). | Medium | `Backend/docker-compose.yml` | X5, X6, X12 |
| AP9 | **No cross-service contract test** that a token from Identity with the V8 permissions is accepted by Approval (X11); tests use `TestIdentity`. | Medium | `ApprovalApiIntegrationTest` | X11 |
| AP10 | **Dev seed is policies only.** No sample tasks for manual and UI testing. | Low | `V2__seed_policies.sql` | Dev-only seed |

---

## 4d. Audit (built, port 9007)

The service stores append-only, hash-chained audit records and offers search, per-entity trail and chain verification. No other service sends it records yet.

| # | Gap | Severity | Evidence | Unblocked by |
|---|-----|----------|----------|--------------|
| AU1 | **Kafka ingestion is built; producers' callers and credentials remain.** Audit consumes every `bank.*.v1` topic (de-duplicated, DLT) and records `SERVICE` events, but Identity emits no events (I2) and the relay has not been run against a live cluster. REST callers still need a user JWT with `AUDIT_RECORD`. | Medium | `Audit/.../messaging/AuditEventConsumer.java` | I2, live-cluster test |
| AU2 | **Mechanism available:** `POST /internal/v1/auth/token` (add a service client with `AUDIT_RECORD`). **Original:** Callers need a user JWT with `AUDIT_RECORD`.** Only ADMIN holds it; there are no service credentials, so a real caller would have to forward an admin token (same trade-off as T1). | High | `V9__audit_permissions.sql` | Client-credentials tokens with a dedicated service role |
| AU3 | **Checkpoints closed; external storage open.** `AuditCheckpointService` writes HMAC-signed head-hash checkpoints (`audit_checkpoints`, append-only, V4) and logs each as an `AUDIT-CHECKPOINT` line for log shipping; `GET /api/v1/audit/verify/checkpoints` re-checks them and detects truncation. Needs `bank.audit.integrity.signing-key` (`AUDIT_CHECKPOINT_KEY`). Not done: key rotation, WORM or third-party storage (a superuser who also holds the key can still forge the checkpoint table); the branch column is not part of the record hash. | Medium | `AuditCheckpointService`, `AuditIntegrityJob` | WORM bucket or external timestamping; key rotation |
| AU4 | **Appends are serialised** by one advisory lock, which caps write throughput at one transaction at a time. Fine for the current volume, not for very high event rates. | Medium | `AuditChainLock` | Batch appends, or per-source chains with a periodic merge |
| AU5 | **No retention, archiving or partitioning.** The table grows without limit and `verify` over the whole chain gets slow; partitioning is deferred because it complicates the chain. | Medium | `V2__tamper_evidence.sql` | Time partitions with checkpointed chain segments; archival policy |
| AU6 | **`event_store` has no API.** The table exists and is protected by triggers, but nothing writes to or reads from it (event replay). | Low | `V1__init_schema.sql` | Event replay requirements |
| AU7 | **Branch scope and IP masking closed (flag-gated); payload masking open.** With `bank.audit.access.branch-scope` records carry a `branch_code` (taken from the event payload) and non-bypass callers only see their branch (404 otherwise). With `mask-ip` the client IP is masked unless the caller has `AUDIT_VIEW_SENSITIVE` (Identity V15: ADMIN, AUDITOR). Payloads are still returned in full. Records without a branch are visible only to bypass roles. | Medium | `AuditServiceImpl`, `AuditResponseMasker` | Per-field payload masking by permission |
| AU8 | **Redaction is key-name based.** A secret in a free-text value or under an unexpected key is stored as sent; sensitive keys are matched by fragments, so a harmless key such as `pinned` is masked too. | Low | `PayloadSanitizer` | Schema per action, or an allow-list of payload keys |
| AU9 | **Scheduled verify and alert closed; export open.** `AuditIntegrityJob` verifies the chain and the checkpoints every `verify-interval` (6h), logs `AUDIT-ALERT` and sets the gauge `audit.integrity.broken`; wiring that gauge and log line to a pager is up to ops (X7). No CSV/PDF export for investigators. | Low | `AuditIntegrityJob` | Reporting service; alert rule on the gauge |
| AU10 | **Not in docker-compose or per-service CD** (X5, X6). Shared DTOs were added to CommonsDTO 1.1.0 without a version bump (X12). | Medium | `Backend/docker-compose.yml` | X5, X6, X12 |
| AU11 | **No cross-service contract test** that an Identity token with the V9 permissions is accepted by Audit (X11); tests use `TestIdentity`. | Medium | `AuditApiIntegrationTest` | X11 |

---

## 4e. Notification (built, port 9008)

The service queues templated email, delivers it with a background worker (SMTP, MailHog in dev) using exponential backoff, and keeps every attempt. It receives notifications through REST only; no other service calls it yet.

| # | Gap | Severity | Evidence | Unblocked by |
|---|-----|----------|----------|--------------|
| N1 | **Mostly closed.** Notification also consumes `bank.identity.mfa.v1`, `bank.customer.v1` and `bank.account.v1`; DLT records are counted by `bank.notification.events.dead_lettered`. MFA topic caveats: delivery is asynchronous, retention is 10 minutes, and broker ACLs restricting the topic are not set up. Older customers may have no email. **Earlier state:** Event ingestion is partial. Notification consumes `bank.approval.v1` and `bank.transaction.v1` and queues alerts for `approval.approved`, `approval.rejected` and `transaction.posted` to one configured operations mailbox (`bank.notification.events.recipient`), idempotent through `externalId = evt:<eventId>`. Not covered: `account.status-changed` (its template addresses the customer, and events carry no contact, see N5), `transaction.failed` (no template), Customer events, and notifying the submitting employee (only a user id is known). The alert refers to accounts by id, not account number. Own outbox events (`notification.sent` / `notification.failed`) are still relayed to a topic nobody consumes. | Medium | `Notification/.../messaging/` | N5 (contact lookup), a `TRANSACTION_FAILED` template |
| N2 | **CLOSED (see I1).** Identity MFA was not wired. `LoggingEmailMfaCodeDelivery` still only logs the code. MFA runs before a token exists, so Identity cannot present a user JWT; the endpoint needs service credentials. | High | `Identity/.../mfa/LoggingEmailMfaCodeDelivery.java`; I1 | Client-credentials token with a dedicated service role (T1, AU2), then an Identity `MfaCodeDelivery` implementation that calls `POST /api/v1/notifications` with the `MFA_CODE` template |
| N3 | **CLOSED:** services no longer call the send endpoint; they publish events. The client `notification-service` is used only for the Customer contact lookup. **Original:** Callers need a user JWT with `NOTIFICATION_SEND`.** Same trade-off as T1 and AU2: no service credentials, so a service would have to forward a staff token. | High | `V10__notification_permissions.sql` | Client-credentials tokens |
| N4 | **Only the EMAIL channel is delivered.** `SMS` and `IN_APP` exist in the enum and behind the `NotificationChannelSender` port, but there is no sender, and an SMS or in-app request is rejected with 422. | Medium | `ChannelSenders`, `NotificationServiceImpl.send` | SMS provider, in-app inbox table and API |
| N5 | **CLOSED for event mail:** customer-addressed events (account opened or status changed, customer status, KYC reviewed) are mailed to the email Customer holds, looked up with the `notification-service` client (`bank.notification.contact-lookup.enabled`); customers with no email are skipped. **Still open:** the manual `POST` send path trusts the caller-supplied recipient. **Original:** Recipient is caller-supplied. The service does not look up the customer's verified contact details or check that the address belongs to the customer. | Medium | `SendNotificationRequest.recipient` | Customer contact lookup (client with circuit breaker) or an event-fed read model |
| N6 | **No opt-out, preferences or throttling.** There is no per-customer consent, quiet hours, per-recipient rate limit or de-duplication window, and no request throttling at the Gateway (X3). A caller could flood a customer. | Medium | - | Preferences store, rate limiter (X3) |
| N7 | **No provider feedback.** Bounces, complaints and delivery receipts from a real provider (SendGrid, SES) are not handled; SENT means the SMTP server accepted the message. No provider failover. | Medium | `SmtpEmailSender` | Provider API sender, webhook endpoint with signature verification |
| N8 | **No retention or partitioning.** `notifications` and `notification_attempts` grow without limit; non-sensitive bodies (and masked-in-API recipients) are stored in clear text. | Medium | `V1__init_schema.sql` | Time partitions or a purge job; encrypt or drop bodies after delivery |
| N9 | **Operational visibility is thin.** No metrics (queue depth, age of the oldest PENDING, failure rate), no alert when a notification becomes FAILED, and FAILED rows need a manual retry. The worker polls every 5 seconds. | Medium | `NotificationDispatcher` | X7 (Micrometer), alert rule on `notification.failed`, optional automatic requeue after an outage |
| N10 | **Sensitive notifications cannot be retried.** Their body is erased after delivery or final failure by design, so an operator retry is rejected; the caller must queue a new one. | Low | `Notification.retry` | Accepted behaviour; revisit if one-time codes are issued by retry |
| N11 | **CLOSED:** `NotificationServiceImpl` takes a per-`externalId` advisory lock before the lookup, so concurrent calls return the first notification (tested with 4 parallel requests). | Low | `NotificationRepository.lockExternalId` | None |
| N12 | **History closed; rest open.** Every template create and edit stores the full content, version and actor in `notification_template_history` (V4), readable at `GET /api/v1/notification-templates/{code}/history` (`NOTIFICATION_TEMPLATE_MANAGE`). Still plain text only: no HTML, attachments or localisation; edits are not maker-checker controlled or sent to Audit. | Low | `TemplateRenderer`, `NotificationTemplateServiceImpl` | HTML templates with a safe renderer, Audit service integration |
| N13 | **Branch scope closed (flag-gated).** With `bank.notification.access.branch-scope` notifications carry a `branch_code` (from the event payload or `branchCode` on the send request) and non-bypass callers only list, read, retry or cancel their own branch (404 otherwise). Notifications without a branch (approval decisions, MFA codes) are visible only to bypass roles. Subjects are still not masked. | Medium | `NotificationBranchScope` | Masking by permission |
| N14 | **Not in docker-compose or per-service CD** (X5, X6). Shared DTOs were added to CommonsDTO 1.1.0 without a version bump (X12). | Medium | `Backend/docker-compose.yml` (MailHog exists, the service does not) | X5, X6, X12 |
| N15 | **No cross-service contract test** that an Identity token with the V10 permissions is accepted by Notification (X11); tests use `TestIdentity`. The MailHog path is covered only by a mocked `JavaMailSender`. | Medium | `NotificationApiIntegrationTest` | X11; a Testcontainers MailHog/GreenMail test |

---

## 5. Services still to build, and what each unblocks

Only database migrations exist for these under `Backend/infra/db/migration/`; no code, no CI entry.

| Service | Closes these gaps |
|---------|-------------------|
| **Approval** | Built (see 4c). Still needs the callers wired (AP1): A2, C4, T2 |
| **Ledger** | A1 (balance snapshots), reconciliation |
| **Transaction** | Built (see 4b). X4 (idempotency) and A5 (limits) addressed for money movement |
| **Notification** | Built (see 4e). Still needs the callers wired (N1, N2): I1, customer alerts from outbox events |
| **Audit** | Built (see 4d). Still needs the Kafka consumer and callers (AU1): I2, C5 |
| **Reporting** | Exports / operational reports (low priority) |

When building each: add it to `ci.yml`, `docker-compose.yml`, the Gateway routes (`Banking-System-Application-config/gateway`),
`ports.txt`, and the Postman folder.

---

## 6. Suggested order

1. **Pipeline fixes (X12, C1, X13):** shared-version BOM, Customer cross-branch test failure, ledger read timeout. (X5 and X6 are closed.)
2. **Eventing foundation (X1, X2):** Kafka dependency, outbox relay, event contract in `docs/contracts.md`.
3. **Edge hardening (X3, I4, X9, X8):** rate limiting, security headers, log redaction.
4. **Observability and tests (X7, X11, A10, C7).**
5. **As services land:** Notification wiring (N2 -> I1) -> Approval integration (AP1: A2, C4, T2) -> Ledger (A1) -> Audit (I2, C5) -> Transaction (X4, A5).
6. **Reconcile docs:** A9, plus mark LLD sections for unbuilt services as "planned".

---

## 7. Summary

| Area | High | Medium | Low |
|------|------|--------|-----|
| Cross-cutting | 5 | 5 | 2 |
| Identity | 2 | 2 | 2 |
| Customer | 2 | 2 | 3 |
| Account | 3 | 5 | 2 |
| Approval | 2 | 6 | 2 |
| Audit | 2 | 5 | 4 |
