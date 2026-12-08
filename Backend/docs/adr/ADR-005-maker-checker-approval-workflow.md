# ADR-005: Maker-Checker Approval Workflow

Status: Accepted

## Context

High-risk banking actions need internal control, review, and clear separation between request creation and approval.

## Decision

Require a maker-checker approval workflow for selected critical operations such as high-value transfers, account freezes, and role changes.

## Consequences

- Critical actions move through a pending approval state before posting.
- Checkers must capture a decision reason.
- Approval data becomes part of the audit trail and compliance story.

## Implementation notes

- Account (freeze, unfreeze, close) and Transaction (high-value and reversals) submit a task to the Approval service with the caller's own token, so the maker is the real user and Approval refuses self-approval. They apply the decision when the `approval.*` event arrives on `bank.approval.v1`. Each integration sits behind `bank.<service>.approval.enabled`.
- KYC review in Customer keeps its own two-person rule (reviewer differs from submitter, reason mandatory) and is not routed through Approval.
