# API documentation (Swagger) and Postman

## Swagger UI (central page on the Gateway)

Start Config, Discovery, Identity and Gateway, then open **http://localhost:9000/** (redirects to `/swagger-ui.html`).
The top-right dropdown lists one entry per microservice (currently `identity-service`, `customer-service`, `account-service` and `ledger-service`). Each OpenAPI document is
loaded **through the Gateway** (`/docs/<service>/v3/api-docs`), and "Try it out" calls go through the Gateway too.

To call protected endpoints: run `POST /api/v1/auth/login` in the page, copy `tokens.accessToken`, click **Authorize**
and paste it (without `Bearer `).

### Adding another microservice

1. Add the `springdoc-openapi-starter-webmvc-api` dependency to the service (it serves `/v3/api-docs`).
2. Gateway routes: an API route plus a docs route (`Path=/docs/<name>/v3/api-docs/**`, `RewritePath=/docs/<name>/(?<segment>.*), /$\{segment}`).
3. Gateway `springdoc.swagger-ui.urls`: one more `{name, url: /docs/<name>/v3/api-docs}` entry.
4. Dev public paths already cover `/docs/*/v3/api-docs/**`.

### Exposure

- `dev` profile (default): documentation is public (no token) so the page works. Real APIs still need a token.
- `prod` profile: `application-prod.yml` in Gateway and Identity switches the documents and the UI off, and the Gateway
  does not list any Swagger path as public.

### Config Server note (important)

Routes and `bank.security.*` are also served by the Config Server (repo branch `config`). Remote values **replace** the
local YAML (lists are replaced as a whole), so the local files only take effect where the remote config does not define the
same key. If `/` or `/swagger-ui.html` answers 401, or the dropdown is empty, copy these into the Gateway's config in the
config repo (dev profile):

```yaml
spring:
  cloud:
    gateway:
      server:
        webflux:
          routes:
            # ...keep the existing routes, add:
            - id: identity-docs
              uri: lb://identity-service
              predicates:
                - Path=/docs/identity/v3/api-docs/**
              filters:
                - RewritePath=/docs/identity/(?<segment>.*), /$\{segment}
            - id: root-to-swagger
              uri: no://op
              predicates:
                - Path=/
              filters:
                - RedirectTo=302, /swagger-ui.html
bank:
  security:
    public-paths:
      # ...keep the existing paths, add:
      - /
      - /swagger-ui.html
      - /swagger-ui/**
      - /webjars/**
      - /v3/api-docs/**
      - /docs/*/v3/api-docs/**
springdoc:
  enable-default-api-docs: false
  swagger-ui:
    urls:
      - name: identity-service
        url: /docs/identity/v3/api-docs
    urls-primary-name: identity-service
```

Identity needs no config-repo change: its document endpoint is made public in code (`OpenApiConfig`).

## Account service (`/api/v1/accounts`, `/api/v1/account-products`, port 9003)
| Method | Path | Permission |
|--------|------|-----------|
| GET | `/account-products` (active products) | ACCOUNT_VIEW |
| POST | `/accounts` (201 + `Location`; body `customerId`, `productCode`, `currency`, `branchCode`; `Idempotency-Key` supported; the customer must be known, ACTIVE and in the branch when the customer check is on) | ACCOUNT_CREATE and access to the branch |
| GET | `/accounts` (filters: `customerId`, `accountNo` prefix, `status`, `branchCode`; `page`, `size` max 100, `sort` one of `accountNo`, `createdAt`, `openedAt`, `status`, `branchCode`), `/accounts/{id}`, `/accounts/{id}/balance` (Ledger read-model, `asOf`), `/accounts/{id}/status-history` (newest first) | ACCOUNT_VIEW |
| POST | `/accounts/{id}/freeze`, `/unfreeze`, `/close` (body `reason`, mandatory). Close needs a zero balance and is final. With `bank.account.approval.enabled=true` they return 202 with `X-Approval-Task-Id` and the account is unchanged until the Approval service approves | ACCOUNT_STATUS_CHANGE |

Out-of-branch accounts are reported as 404 to branch-restricted callers; ADMIN and AUDITOR see every branch. Internal: `GET /internal/v1/accounts/{id}/facts` (service tokens only). Docs: `/docs/account/v3/api-docs` via the Gateway Swagger UI (dev). Details: [../Account/README.md](../Account/README.md).

## Transaction service (`/api/v1/transactions`, port 9005)
| Method | Path | Permission |
|--------|------|-----------|
| POST | `/transfers`, `/deposits`, `/withdrawals` (Idempotency-Key) | TRANSACTION_CREATE |
| POST | `/{id}/reverse` (Idempotency-Key, body reason) | TRANSACTION_CREATE |
| POST | `/{id}/approve`, `/{id}/reject` (body reason) | TRANSACTION_APPROVE |
| POST | `/{id}/retry` | TRANSACTION_RETRY |
| GET | `` (filters, `status=PENDING_APPROVAL` is the checker inbox), `/{id}`, `/{id}/history` | TRANSACTION_VIEW |

Docs: `/docs/transaction/swagger-ui.html` via the Gateway (dev). Details: [../Transaction/README.md](../Transaction/README.md).

## Approval service (`/api/v1/approvals`, port 9006)
| Method | Path | Permission |
|--------|------|-----------|
| POST | `/tasks` (201; 409 if already pending) , `/tasks/{id}/cancel` (maker only) | APPROVAL_CREATE |
| POST | `/tasks/{id}/approve`, `/tasks/{id}/reject` (body reason) | APPROVAL_DECIDE |
| GET | `/tasks/inbox` (checker inbox, excludes own tasks) | APPROVAL_DECIDE |
| GET | `/tasks` (filters), `/tasks/{id}`, `/policies`, `/policies/{policyCode}` | APPROVAL_VIEW |
| PUT | `/policies/{policyCode}` | APPROVAL_POLICY_MANAGE |

Docs: `/docs/approval/v3/api-docs` via the Gateway Swagger UI (dev). Details: [../Approval/README.md](../Approval/README.md).

## Audit service (`/api/v1/audit`, port 9007)
| Method | Path | Permission |
|--------|------|-----------|
| POST | `/events` (201, append-only) | AUDIT_RECORD |
| GET | `/events` (filters: `entityType`, `entityId`, `actorId`, `action`, `sourceService`, `correlationId`, `from`, `to`), `/events/{id}`, `/entities/{entityType}/{entityId}/trail` | AUDIT_VIEW |
| GET | `/verify` (optional `fromId`, `toId`) recomputes the hash chain | AUDIT_VERIFY |

Docs: `/docs/audit/v3/api-docs` via the Gateway Swagger UI (dev). Details: [../Audit/README.md](../Audit/README.md).

## Notification service (`/api/v1/notifications`, `/api/v1/notification-templates`, port 9008)
| Method | Path | Permission |
|--------|------|-----------|
| POST | `/notifications` (201 queued; 200 when the `externalId` was already used). Template + `params`, or `subject` + `body` | NOTIFICATION_SEND |
| GET | `/notifications` (filters: `status`, `channel`, `recipient`, `templateCode`, `correlationId`, `from`, `to`), `/notifications/{id}`, `/notifications/{id}/attempts` | NOTIFICATION_VIEW |
| POST | `/notifications/{id}/retry` (FAILED only), `/notifications/{id}/cancel` (PENDING only) | NOTIFICATION_RETRY |
| GET | `/notification-templates`, `/notification-templates/{code}` | NOTIFICATION_VIEW |
| POST | `/notification-templates` (201; 409 if the code exists), PUT `/notification-templates/{code}` (send `version`) | NOTIFICATION_TEMPLATE_MANAGE |

Delivery is asynchronous: a 201 means queued. A background worker sends email over SMTP (MailHog in dev, UI on port 8025) with exponential backoff. Docs: `/docs/notification/v3/api-docs` via the Gateway Swagger UI (dev). Details: [../Notification/README.md](../Notification/README.md).

## Postman

Files in [postman/](postman/):

- `identity.postman_collection.json` - Auth, Users, Admin, JWKS (+ a "Manual only" folder). Test scripts save
  `accessToken`, `refreshToken`, `challengeToken`, `userId` and `roleId` automatically; every request after login sends the
  token as Bearer.
- `customer.postman_collection.json` - Branches, Customers, KYC. `POST /api/v1/customers` requires `email` (unique) and takes an optional E.164 `phone`; responses return them masked. Reuses the `accessToken` saved by the Identity login and
  saves `customerId` / `kycRecordId`. KYC review must be run with a different user than the submitter (maker-checker).
- `account.postman_collection.json` - Products, Accounts (open, search, get, balance), Lifecycle (freeze, unfreeze, close,
  status history). Reuses `accessToken` and `customerId`; saves `accountId` / `accountNo`. Status changes need a MANAGER or
  ADMIN user (ACCOUNT_STATUS_CHANGE).
- `ledger.postman_collection.json` / `transaction.postman_collection.json` - see each collection description for the run order. Transaction needs `accountId` from the Account collection.
- `approval.postman_collection.json` - Tasks (maker), Inbox and decisions (checker, a different user), Policies, Negative. Saves `approvalId`; `accountId` is only used as the example `entityId`.
- `audit.postman_collection.json` - Record (admin), Read, Verify (hash chain), Negative. Saves `auditId` and `auditEntityId`. Recording needs an ADMIN login (AUDIT_RECORD).
- `notification.postman_collection.json` - Queue, Read, Operate (retry, cancel), Templates, Negative. Saves `notificationId` and `templateVersion`. Needs a login with NOTIFICATION_* permissions (ADMIN or MANAGER); mail shows in MailHog at http://localhost:8025.
- `local.postman_environment.json` - `baseUrl` = `http://localhost:9000` (the Gateway), seed users and passwords.

Steps: Import the collections, select the **Banking System - Local (Gateway)** environment, run **Auth > 1. Login**, then use any
request. For `admin` / `manager1` / `auditor1` use **Auth > 2** then **3** (the MFA code is printed in the Identity log
in dev, `[DEV ONLY]`; put it into the `mfaCode` environment variable).

To regenerate a collection straight from the live spec instead (always up to date, no test scripts):
Postman > Import > Link > `http://localhost:9000/docs/identity/v3/api-docs`.
