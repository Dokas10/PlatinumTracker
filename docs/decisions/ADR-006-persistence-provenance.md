# ADR-006: Keep persistence portable and guide evidence traceable

**Status:** Accepted, revised 2026-12-15

## Decision

Use Room on Android and SQLite for the local backend. Use stable identifiers, UTC timestamps, explicit versioned migrations, and relational records; avoid database-specific behavior that blocks later PostgreSQL use. Do not provision a hosted database for the MVP. Persist `steam_achievement_state`, `manual_achievement_state`, and `guide_step_progress` independently as three distinct user-state concepts.

Guide content is versioned; each claim links to evidence, and each source records author/publisher, URL, access date, attribution, rights basis/license or permission evidence, allowed uses, and review date. Factual verification and rights clearance are independent.

Persist canonical `guide_step_progress`, detailed operation history, and minimal idempotency records separately. `guide_step_progress` is keyed by user, guide, guide version, and step. For each accepted operation, record the operation ID, request identity and payload, server receipt timestamp, monotonic server sequence per user/step, and resulting canonical `guide_step_progress` in detailed history. Assign timestamp, sequence, canonical update, history, and idempotency result atomically. Resolve competing writes by receipt timestamp, then higher sequence for equal timestamps. Do not use client clocks.

Retain detailed operation history for 90 days from server receipt while the account is active, then automatically delete expired history. History supports audit/recovery; it is not the source of canonical `guide_step_progress`. Current `guide_step_progress` remains for the active account and is returned with authenticated guide content.

Separately retain one compact idempotency record per accepted `(user_id, operation_id)` for the lifetime of the account. Store only the complete request identity/payload, original operation receipt timestamp/sequence, original canonical result including its timestamp/sequence, and response-contract version needed to reproduce the original response exactly. Do not retain client/device metadata or unrelated request data in this record. A retry with the same identity returns that original result without reapplying the update, even after detailed history expires; reuse of the ID with a different identity or payload returns `409 Conflict`. Account-lifetime retention is necessary to guarantee this behavior; the 90-day history expiry does not remove idempotency protection.

When account deletion begins, disable the account and revoke all sessions first. Immediately delete all user-specific `manual_achievement_state`, `guide_step_progress`, detailed operation history, minimal idempotency records, and server-side pending guide-progress operations; do not retain or anonymize them. Reject delayed offline operations after revocation. Steam-derived data may use the existing pending-cleanup process, but deletion of all the listed user-specific state and guide-progress records must complete before the endpoint responds, including a `202 deletion_pending` response for remaining Steam-derived cleanup.

## Terminology

Use the following terms consistently across architecture decisions, API contracts, database models, and Android implementation:

- `steam_achievement_state`: achievement state observed from Steam, including its availability and observation timestamp.
- `manual_achievement_state`: a user-entered annotation about an achievement. It is independent of Steam observations and never changes Steam completion.
- `guide_step_progress`: a user's completion state for an individual guide step, scoped to a specific guide version.

Persist `steam_achievement_state`, `manual_achievement_state`, and `guide_step_progress` independently; none is derived from or overwrites either of the others. Do not use the generic term `manual_state` when referring to these distinct concepts. Completing a guide step never automatically completes an achievement. Changing `manual_achievement_state` never modifies `steam_achievement_state` or `guide_step_progress`, and Steam synchronization never overwrites `manual_achievement_state` or `guide_step_progress`.

## Consequences

`DELETE /api/v1/account` disables the account and revokes all sessions before canceling sync. Delete `manual_achievement_state`, `guide_step_progress`, detailed operation history, idempotency records, and server-side pending guide-progress operations synchronously before the endpoint responds; retain or anonymize none of them. Retry pending Steam-derived cleanup at startup/hourly and finish it within 30 days. Retain minimal non-identifying operational logs for 30 days. Keep migrations explicit and local; no hosting or schema migration is implemented by this ADR.

Account-lifetime idempotency records grow with the number of accepted unique operations and cannot be expired or discarded while the account exists without weakening the approved replay guarantee. Limit their contents to the fields above, create one record per unique operation, measure representative storage use, monitor per-account and aggregate growth, and establish capacity-based alerts and any ingress rate controls from measured usage before deployment. Do not invent a retention cap or delete records to relieve storage pressure. An operational capacity target and the measured rate-control values remain to be established before production.

## Decision history

The prior accepted decision required portable persistence and guide provenance but did not define guide-progress records or their deletion/retention. This revision adds the approved cross-device progress persistence and account-deletion requirements without changing the existing database portability or guide-provenance decisions. The guide-progress retention policy now distinguishes 90-day detailed history from account-lifetime minimal idempotency records. No schema or migration is defined here.
