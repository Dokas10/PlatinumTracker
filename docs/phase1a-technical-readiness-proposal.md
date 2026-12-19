# Phase 1A Technical Readiness Proposal

**Status:** The local HTTPS architecture and mkcert development workflow are approved. M1 configures Uvicorn native TLS startup and Android debug-only CA trust; each developer must generate and install their own local CA and certificate. Generated keys and certificates are never committed. This does not authorize production certificate/hosting decisions, live Steam/OpenID requests, external account connections, new infrastructure, or dependencies.

## Local HTTPS development

The approved local HTTPS architecture, Windows `mkcert` setup commands, emulator trust instructions, `backend/run-https.ps1` usage, renewal workflow, and key-handling rules are maintained in [Local HTTPS Development (Phase 1A)](local-https-development.md).

## M2 backend completion and evidence

The product owner manually merged [PR #5](https://github.com/Dokas10/PlatinumTracker/pull/5) on 2026-12-18. Merge commit `41b3310` contains backend implementation `bebbe80`, coverage tooling `022c519` and CI `86c59ba`. R3.5 accepted all nine corrective findings and R4.2 independently reviewed the result. The Copilot request command succeeded, but no submitted review was confirmed. Record this as unconfirmed, without inferring approval.

Both the [PR run](https://github.com/Dokas10/PlatinumTracker/actions/runs/50388125020/job/155458532315) and the [master run after merge](https://github.com/Dokas10/PlatinumTracker/actions/runs/50389593478/job/155463665469) passed **220 tests** (190 application and 30 coverage CLI cases), zero failed or skipped.

| Metric | Covered / total | Measured | Required |
|---|---:|---:|---:|
| Statements (lines) | 522 / 537 | 97.21% | ≥95% |
| Branches | 78 / 82 | 95.12% | ≥90% |
| Combined | 600 / 619 | 96.93% | ≥95% |

M1 local HTTPS is complete. The owner confirmed emulator HTTPS separately from the independent loopback TLS checks. Android sign-in, callback processing, encrypted token storage and the mandatory access gate remain pending. The mock identity provides no real Steam credentials or evidence of provider access.

## Approved decision register, 31–48

The approved R3.4 corrective checkpoints supplement the Phase 1A contracts recovered from `0f6aad6c`. R3.5 independently accepted their implementation. The R4 and R5 checkpoints below establish test and CI policy.

| Decision | Approval record | Contract or evidence |
|---|---|---|
| 31 | R3.4.2 | [ADR-005](decisions/ADR-005-api-contract.md) defines duplicate state handling and concurrent submissions. |
| 32–33 | R3.4.3 | [ADR-003](decisions/ADR-003-auth-session.md) fixes the trusted origin and requires both environment settings. |
| 34–35 | R3.4.4 | [ADR-007](decisions/ADR-007-privacy-operations.md) specifies cooperative cleanup shutdown and the single delayed warning. |
| 36–37 | R3.4.5 | ADR-007 limits periodic error logging to the approved fields and four categories. |
| 38 | R3.4.6 | [ADR-006](decisions/ADR-006-persistence-provenance.md) serializes migration checks and atomic application. |
| 39–40 | R3.4.7 | ADR-005 orders host, HTTPS and request validation. ADR-003 scopes the private route guard. |
| 41 | R3.4.8 | ADR-003 and ADR-005 define digest comparison and safe retry for a wrong verifier. |
| 42 | R3.4.9.1 | Audit each QA-009 gap against behavior, setup and assertions. Classify as COVERED, PARTIALLY COVERED, NOT COVERED or NOT APPLICABLE with justification. Recommend only demonstrated gaps. |
| 43 | R3.4.9.2 | Add P01–P09 covering exchange after purge, authorization rollback, deterministic competing authorizations and exchanges, invalid redirect, malformed PKCE challenge and verifier, startup cleanup and restart persistence. R3.5 verified 23/23 behavioral requirements. |
| 44 | R4.1.1 | Pin pytest-cov 7.0.0 for development only. Measure the complete backend suite with branch coverage and inspect per-module gaps. |
| 45 | R4.1.2 | Enforce all three minimums above independently. Require tests for critical security behavior regardless of percentages. No artificial exclusions. |
| 46 | R4.1.3 | T01–T04 verify deleting-account rejection without consuming a handoff or issuing a session, existing-session denial, exact logout errors without revocation, invalid hosts before database creation and direct redirect rejection without writes. Seven cases extended 183 to 190. |
| 47 | R4.1.4 | The [standard-library CLI](../backend/scripts/check_coverage.py) checks JSON structure, enabled branch measurement and raw integer counts. Reject negative, inconsistent or impossible counts and zero denominators. Compare each fraction by integer multiplication without rounding. Print each result. Exit 0 for success, 1 for missed thresholds and 2 for invalid input. |
| 48 | R5.4.2 | [Backend CI](../.github/workflows/backend-ci.yml) runs on PRs into master and pushes to master without path filters. Use Ubuntu latest, Python 3.14, read-only contents permission and a ten-minute timeout. Any installation, test or coverage failure fails the job. |

### Required check and reproduction

[Ruleset 29489553](https://github.com/Dokas10/PlatinumTracker/rules/29489553) requires **Backend tests and coverage** from GitHub Actions (app 15368) on the default branch with strict checks. The workflow invokes the CLI for the three thresholds. The separate repository coverage rule remains unchanged. A missing check is not a pass.

From `backend/`, CI uses the existing development requirements, which include runtime dependencies. The pytest fixtures supply the isolated SQLite path and trusted test origin. The commands below reproduce the hosted steps. For local work, direct generated reports, coverage data and temporary databases outside the repository.

```sh
python -m pip install -r requirements-dev.txt
python -m pytest --cov=app --cov-branch --cov-report=term-missing --cov-report=json:coverage.json
python scripts/check_coverage.py coverage.json
```

## Approved decisions 49–52

- **49.** On reclaim, record the expired lease deadline, increment the expiry count and replace the lease generation in one serialized transaction. Compare successive deadlines for the same operation, including exactly 900,000 ms apart. Persist a pending Page on the second expiry within that window. Repeated polls, concurrent claims and restarts count each generation once. Emit locally after commit and acknowledge under the current fence before finalizing. A crash before acknowledgement can repeat delivery.
- **50.** Treat active with a pending operation exactly like deleting without one. Require explicit reconciliation. Block access, creation of a replacement operation, automated claims and cleanup. Log only a sanitized inconsistency. Preserve generic server errors and Android behavior under Decision 25.
- **51.** For the single mock subject, capture the generation at login creation. Under the write lock check the generation and account state at authorization and exchange. Advance the generation at initial and final commit. Attempts from before or during deletion cannot recreate the account. Preserve Decision 31 retention independently of validity.
- **52.** Revoke and remove all sessions including expired and revoked hashes in the initial transaction. A rollback undoes all writes. After commit never restore sessions or hashes. Deleted tokens receive 401 invalid_session. Only the durable operation supports recovery.

## M3 local validation

M3 implements Decisions 49–52 for the mock backend. M3 backend deletion merged into `master` in [PR #8](https://github.com/Dokas10/PlatinumTracker/pull/8) at `4834954`. Independent QA accepted the M3.7.1 fixes in M3.7.2. The local Python 3.14 run passed 284 tests with no failures or skips, including 16 additional regression cases. The official checker passed all three gates using raw counts.

| Metric | Covered | Result | Minimum |
| --- | ---: | ---: | ---: |
| Lines | 866/886 | 97.74% | 95% |
| Branches | 166/174 | 95.40% | 90% |
| Combined | 1032/1060 | 97.36% | 95% |

- **F01.** Acknowledge the repeated-expiry Page only after a complete local write and flush. Filtering, short writes and output failures leave the alert pending for recovery. A restart can repeat delivery without recounting an expiry.
- **F02.** The deletion worker emits poll metrics locally under normal Uvicorn settings without changing the root logging level.
- **F03.** The watchdog starts before the first recovery scan and writes heartbeat alerts outside the event loop. A permanently blocked `stderr` can still stall the watchdog while it waits for output.
- **F04.** Classify filesystem errors by transaction phase. Reconcile uncertain commits before reporting an outcome. Preserve the existing four HTTP 503 responses.

The [post-merge Backend CI run](https://github.com/Dokas10/PlatinumTracker/actions/runs/50429039372) on `4834954` passed 284 tests and confirmed the same three counts above. The merge includes `5559029` and `6684bf3`. No Copilot review was visible at closure.

The final transaction rechecks lease expiry and renewal failure after the delete. Regression tests verify rollback of both the cascade and generation change. External alert delivery, Android authentication and real Steam/OpenID integration remain outside M3.

## Durable account-deletion recovery

### M3 backend lifecycle

1. In one durable database transaction, mark the account disabled, revoke and remove its sessions, advance the mock generation and create one pending deletion operation. Do not start destructive cleanup unless this transaction commits. A unique pending operation per account prevents duplicate records.
2. Immediately attempt mandatory cleanup synchronously. All account-scoped operations are rejected while a pending deletion operation exists. Revoked or unknown sessions receive `401 invalid_session`. If the account is in the inconsistent `deleting` state without a pending operation, the backend must instead fail closed using the existing generic server-error behavior defined by Decisions 24–25; it must not treat this state as a normal deletion operation or introduce a deletion-specific response.
3. If synchronous cleanup fails, update and retain the pending operation created in step 1 with the sanitized failure category, attempt metadata, and next retry time, then return HTTP `503` with `error.code: "deletion_incomplete"`. Do not create a second operation. The account remains disabled; Android clears the local session and associated pending offline operations. The response is not a success indication.
4. A backend-owned worker retries the durable operation. It runs a recovery scan at startup and polls for due operations while running. Cleanup steps must be safe to repeat and must not reactivate the account.
5. Once all mandatory cleanup succeeds, atomically remove the pending account-deletion operation and all remaining account/authentication identifiers with the final user-specific cleanup. Do not retain tombstones or revoked-session hashes. Return `204 No Content` only when mandatory deletion is complete and no residual Steam-derived cleanup remains. If residual Steam-derived cleanup remains, return `202 Accepted` with `status: "deletion_pending"` and `deletion_due_by`, and track that work through a separate residual Steam cleanup recovery record, distinct from the account-deletion operation. This separate record must contain no account or authentication identifiers and must be limited exclusively to completing residual Steam-derived cleanup. Its exact non-identifying correlation and cleanup mechanism remains unspecified and requires a separate explicit decision and approval before implementation. The separate residual cleanup recovery process retries pending work at backend startup and hourly while running. All residual Steam-derived cleanup must be completed within 30 days, as represented by `deletion_due_by`. These retries must use only the separate residual cleanup recovery record and must never recreate, retain, or depend on the account-deletion operation or account/authentication identifiers.

The approved design limits the pending record to the minimum non-authenticating state required to target and resume deletion: an opaque account reference, operation state/timestamps, attempt count, next-attempt time, a worker lease/fencing value, and a sanitized last failure category. It contains no session tokens, token hashes, Steam credentials, or unnecessary personal data. Migration 0003 implements this model including Decision 49 alert state.

### Approved SQLite persistence model

**Status: M2 and M3 backend migrations implemented.** Preserve `0001_initial.sql` unchanged (`games` and `achievement_definitions`). M2 implements `0002_auth_persistence.sql` with `users`, `app_sessions`, `login_attempts`, and `auth_handoffs`. The M3 account-deletion migration (`pending_account_deletions` and deletion recovery support) follows the authentication migration so its foreign keys target the established account tables, using `0003_account_deletion.sql`. The existing SQLite wrapper enables foreign keys per connection and runs numbered migrations under `BEGIN IMMEDIATE`.

Store operational times as UTC epoch milliseconds in SQLite `INTEGER` columns. Use opaque UUID `TEXT` identifiers for `user_id`, `operation_id`, and `lease_owner`; `app_sessions` is keyed by a BLOB token hash and never stores the bearer token. Use an allowlisted `last_failure_code`, never a raw exception message.

The identity constraint includes a future Steam identity shape for completeness, but Phase 1A may create mock identities only. Enabling real Steam identities remains separately gated by explicit approval.

#### Core tables

| Table | Required columns and constraints |
|---|---|
| `users` | `user_id TEXT PRIMARY KEY`; `identity_source TEXT NOT NULL CHECK (identity_source IN ('mock','steam'))`; nullable `steamid64 TEXT UNIQUE`; nullable `mock_subject TEXT UNIQUE`; `status TEXT NOT NULL CHECK (status IN ('active','deleting'))`; `created_at_ms INTEGER NOT NULL`; nullable `last_login_at_ms INTEGER`; nullable `deletion_requested_at_ms INTEGER`. Add `CHECK ((identity_source = 'mock' AND mock_subject IS NOT NULL AND steamid64 IS NULL) OR (identity_source = 'steam' AND steamid64 IS NOT NULL AND mock_subject IS NULL))` and `CHECK ((status = 'active' AND deletion_requested_at_ms IS NULL) OR (status = 'deleting' AND deletion_requested_at_ms IS NOT NULL))`. There is no persisted `deleted` status. |
| `app_sessions` | `token_hash BLOB PRIMARY KEY` (hash only, never the bearer token); `user_id TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE`; `created_at_ms INTEGER NOT NULL`; `expires_at_ms INTEGER NOT NULL CHECK (expires_at_ms > created_at_ms)`; nullable `revoked_at_ms INTEGER`. Index `(user_id, revoked_at_ms)` for revocation and account deletion. |
| `auth_generation` | Single row with `singleton_id = 1` and nonnegative `generation` initially zero. |
| `login_attempts` | Nonnegative `generation INTEGER NOT NULL DEFAULT 0` for compatibility with existing attempts. `attempt_id TEXT PRIMARY KEY` (opaque, random, non-authorizing reference); `state_hash BLOB NOT NULL UNIQUE` (SHA-256 of state; never raw state); `code_challenge TEXT NOT NULL` (S256 challenge; never the verifier); `redirect_uri TEXT NOT NULL` (exact allowlisted URI); `created_at_ms INTEGER NOT NULL`; `expires_at_ms INTEGER NOT NULL CHECK (expires_at_ms = created_at_ms + 600000)`; nullable `completed_at_ms INTEGER`. Index `expires_at_ms` for retention cleanup. Retain until 24 hours after `expires_at_ms`, then purge; retention does not extend the 10-minute validity period. |
| `auth_handoffs` | `attempt_id TEXT PRIMARY KEY REFERENCES login_attempts(attempt_id) ON DELETE CASCADE` (one handoff per attempt; no URL credential); `created_at_ms INTEGER NOT NULL`; `expires_at_ms INTEGER NOT NULL CHECK (expires_at_ms = created_at_ms + 120000)`; nullable `consumed_at_ms INTEGER`. The attempt key and nullable consumption timestamp support single-use conditional consumption. Index `expires_at_ms` for periodic cleanup of consumed or expired records. |
| `pending_account_deletions` | `operation_id TEXT PRIMARY KEY`; `user_id TEXT NOT NULL UNIQUE REFERENCES users(user_id) ON DELETE CASCADE`; `state TEXT NOT NULL CHECK (state IN ('leased','retry_wait'))`; `created_at_ms INTEGER NOT NULL`; `updated_at_ms INTEGER NOT NULL`; `attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0)`; `failure_count INTEGER NOT NULL DEFAULT 0 CHECK (failure_count >= 0)`; `lease_expiration_count INTEGER NOT NULL DEFAULT 0 CHECK (lease_expiration_count >= 0)`; `alert_pending INTEGER NOT NULL DEFAULT 0` (0 or 1), nullable `last_lease_expired_at_ms INTEGER`, `last_attempt_at_ms INTEGER`, `last_failure_at_ms INTEGER`, `last_failure_code TEXT`, `next_attempt_at_ms INTEGER`, `lease_owner TEXT`, `lease_expires_at_ms INTEGER`; `lease_generation INTEGER NOT NULL DEFAULT 0 CHECK (lease_generation >= 0)`. Add a table constraint equivalent to `CHECK ((state = 'leased' AND lease_owner IS NOT NULL AND lease_expires_at_ms IS NOT NULL AND next_attempt_at_ms IS NULL) OR (state = 'retry_wait' AND next_attempt_at_ms IS NOT NULL AND lease_owner IS NULL AND lease_expires_at_ms IS NULL))`. `UNIQUE(user_id)` permits at most one outstanding operation per account. |
| `deletion_worker_health` (optional) | A service-wide singleton if no equivalent process heartbeat exists: `singleton_id INTEGER PRIMARY KEY CHECK (singleton_id = 1)`; `last_poll_at_ms INTEGER NOT NULL`; nullable `last_successful_recovery_at_ms INTEGER`; nullable sanitized `last_error_code TEXT`. It must contain no account, session, or operation identifier. An equivalent structured process heartbeat may replace this row. |

`login_attempts` and `auth_handoffs` are distinct from `users` and `app_sessions`; only `auth_handoffs` references its login attempt. They contain no bearer token or PKCE verifier. The only callback URL value permitted is the non-authorizing `attempt_id`; a bare callback is also valid. Exchange sends `attempt_id` and verifier over verified HTTPS. The access token is returned only in the HTTPS response body.

### Authentication attempt and handoff lifecycle

The backend is authoritative for expiration. It validates `now < expires_at_ms` during mock authorization, handoff creation, and exchange. In Phase 1A, mock authorization and handoff creation are performed together by the approved mock authorization endpoint; no real provider callback or Steam/OpenID interaction occurs. Once expired, a login attempt cannot be authorized, completed, or exchanged, even while its record remains for 24 hours after expiry. Under Decision 29, retained-expired, unknown, and purged attempts all return the same unchanged HTTP `410 Gone` response with `error.code: "login_attempt_expired"` and the existing message. Do not reveal whether the attempt existed or was purged, add another error code, or use `401 invalid_session`. Android abandons the attempt and starts a new one without clearing an existing authenticated session.

Complete mock authorization by validating the stored attempt, marking it completed, and inserting its handoff in one transaction. In Phase 1A, `GET /api/v1/auth/mock/authorize?attempt_id={uuid}` performs this operation and redirects to the Android custom-scheme callback containing only the non-authorizing `attempt_id`. No real provider callback or Steam/OpenID interaction occurs. Exchange uses `BEGIN IMMEDIATE` and conditionally marks the handoff consumed only if it is unconsumed, unexpired, and its login attempt is still valid; it validates the submitted verifier against the stored S256 challenge and creates/looks up the mock user and inserts the session in the same transaction. Return the access token only after commit and only in the HTTPS response body. A failed or concurrent exchange cannot consume a handoff more than once.

SQLite's `BEGIN IMMEDIATE`, primary/unique constraints, and conditional updates serialize writes across backend workers sharing the same local database file. This guarantee is for a shared local SQLite file on one host, not a network filesystem or multi-host deployment. Backend restarts preserve unexpired attempts and handoffs; all validity checks still use server time.

Add partial indexes on `pending_account_deletions(next_attempt_at_ms)` for `state='retry_wait'` and on `pending_account_deletions(lease_expires_at_ms)` for `state='leased'`. The primary key on `operation_id` and unique `user_id` prevent duplicate operation IDs and concurrent deletion records. `lease_generation` is a fencing value incremented on each claim/reclaim; `lease_owner` is a random per-worker instance identifier, not a hostname, developer name, or account identifier.

Every account-owned table must include `user_id NOT NULL REFERENCES users(user_id) ON DELETE CASCADE` and an index beginning with `user_id`. This includes the planned Library snapshots and entries, `tracked_games`, `user_games`, `user_achievements` (with independent Steam/manual state fields), `sync_runs`, `guide_step_progress`, `guide_progress_operation_history`, `guide_progress_idempotency`, and `pending_guide_progress_operations`. Preserve their feature-specific primary/unique keys from PROJECT_SPEC.md. Snapshot entries should also reference their parent snapshot with a cascading composite foreign key. Global catalog, guide, and source tables do not reference a user and are not deleted with an account.

#### Transaction and state transitions

1. Generate an operation UUID and worker-owner UUID in memory. Start `BEGIN IMMEDIATE`, re-read the authenticated user's status and session, and check for an existing pending operation. If the user is active and no operation exists, atomically set `users.status='deleting'` and `deletion_requested_at_ms`, revoke every active session, delete all sessions, advance the mock generation, make any account-scoped in-flight work non-dispatchable, and insert a `pending_account_deletions` row in `leased` state for the request worker (five-minute expiry, generation 1, first attempt counted). Commit this transaction before any mandatory cleanup begins. If it cannot commit, roll back every write, create no operation elsewhere, run no cleanup, and return `503 deletion_not_started`.
2. If the transaction outcome is uncertain, open a fresh connection and reconcile by `user_id` and `operation_id` before any new attempt:
   - `active` account with no pending operation is normal and means the transaction did not start; a new deletion attempt may be considered.
   - `deleting` account with its pending operation means the transaction committed; reuse that operation and resume its durable lifecycle.
   - `deleting` account with no pending operation is inconsistent under Decision 24. Under Decision 25, fail closed, preserve its status, do not reactivate the account, recreate the operation, or begin destructive cleanup; emit a sanitized operational error and require explicit reconciliation. Use existing generic server-error behavior, not a new deletion-specific HTTP status or error code. Android handles it generically without treating the account as deleted, terminating the session, automatically retrying, or initiating another deletion request.
   - Absent account with no pending operation means deletion is complete; create no tombstone.
   - If persisted state cannot be reliably determined, return HTTP `503 Service Unavailable` with:

   ```json
   {
     "error": {
       "code": "deletion_status_unknown",
       "message": "Account deletion status could not be confirmed. Please try again later."
     }
   }
   ```

   Never start a duplicate operation, run cleanup without confirming the durable operation exists, or claim deletion started/completed while state remains unknown.
3. The leased request worker performs the initial synchronous cleanup. Account-scoped handlers and workers must check `users.status='active'` before accepting writes or dispatching work. On cleanup failure, update the existing operation to `retry_wait`, increment `failure_count`, record `last_failure_at_ms` and a sanitized code, set `next_attempt_at_ms` using the approved backoff, and clear the lease. Return `503 deletion_incomplete`; never reactivate the account. If persisting this failure update fails, the original committed row remains leased and becomes recoverable when its lease expires.
4. On startup and every 30-second poll, select due `retry_wait` rows and expired `leased` rows. In a short `BEGIN IMMEDIATE` transaction, conditionally claim each row, set `lease_owner`, set expiry to now plus five minutes, increment `lease_generation` and `attempt_count`, and increment `lease_expiration_count` when reclaiming an expired lease. Renew active leases every minute only when owner and generation still match. If renewal fails or ownership changes, the worker stops and cannot finalize the operation. SQLite's single-writer transaction plus the conditional update and fencing value prevent duplicate active claims; idempotent cleanup protects against a crash after a partial attempt.
5. On successful mandatory deletion, use one final transaction to verify the current lease/fencing value and deleting account state, then advance the mock generation and remove all remaining account-owned rows and the pending operation and delete the `users` row. Cascading foreign keys may perform child-row removal, but the account, remaining user data and pending operation must disappear atomically at commit. There is no durable completed state. If final commit outcome is uncertain, reconcile persisted state before any retry according to the finalization-state table below. Never report success without confirmation, recreate the user, reactivate the account, or retain an authentication tombstone or identifying authentication record after successful deletion.

| Account status | Pending deletion operation | Required interpretation and action |
|---|---|---|
| `active` | Present | Decision 50. Fail closed as for deleting without an operation. Require explicit reconciliation. |
| `active` | Absent | Normal state. A new deletion request may start the approved atomic transaction. |
| `deleting` | Present | Resume durable recovery; preserve the disabled/deleting status. |
| `deleting` | Absent | Inconsistent state under Decisions 24–25: fail closed, preserve status, never reactivate or recreate the operation, perform no destructive cleanup, emit a sanitized operational error, and require explicit reconciliation. Use existing generic server-error behavior, not a new deletion-specific HTTP status or error code; Android does not infer deletion, terminate the session, automatically retry, or initiate another deletion request. |
| Absent | Absent | Treat deletion as completed. |
| Unknown | Unknown | Use the uncertainty contract for the operation phase: `deletion_status_unknown` for initial-transaction uncertainty or `deletion_finalization_unknown` for final-transaction uncertainty. |

`retry_wait` transitions to `leased` when due; a failed leased attempt returns to `retry_wait`; a crashed worker remains `leased` until expiry, then may be reclaimed as a new lease generation. Successful completion deletes the operation row. No transition returns the account to `active`.

For Phase 1A's mocked-only scope, mandatory user-data deletion should normally finish locally and return `204 No Content`. If residual Steam-derived cleanup remains in a future integration, return `202 Accepted` with `status: "deletion_pending"` and `deletion_due_by`, and track it exclusively through a separate residual Steam cleanup recovery record. This record has a lifecycle independent of `pending_account_deletions`, must contain no account or authentication identifiers, and must be limited to completing residual Steam-derived cleanup. Its exact non-identifying correlation and cleanup mechanism requires a separate explicit decision and approval before implementation. The pending account-deletion row must be removed after mandatory deletion succeeds. The separate residual cleanup recovery process retries pending work at backend startup and hourly while running. All residual Steam-derived cleanup must be completed within 30 days, as represented by `deletion_due_by`. These retries must use only the separate residual cleanup recovery record and must never recreate, retain, or depend on the account-deletion operation or account/authentication identifiers.

### Approved retry and concurrency policy

- Make the initial cleanup attempt inline with the DELETE request after the durable disabled state and pending operation are committed.
- Apply Equal Jitter from the very first retry: the initial exponential backoff interval is 30 seconds; randomly select the actual retry delay between 50% and 100% of that interval (15–30 seconds for the first retry). Double the backoff interval after each failure, capped at one hour, and continue retrying indefinitely until mandatory deletion completes. Do not impose a maximum attempt count.
- On backend startup, scan for due pending operations. While running, poll every 30 seconds. Do not bypass a stored future `next_attempt_at` during restart recovery.
- Claim work with an atomic database compare-and-set lease and a monotonically increasing fencing value. The lease lasts five minutes and is renewed every minute while work is active. Only the current lease/fencing value may update retry metadata or finalize the operation. If a worker crashes and its lease expires, a later poll may reclaim the operation. Stale workers must not finalize an operation after losing their lease.
- Enforce at most one pending deletion operation per account. Concurrent DELETE requests must not create competing work; account disablement, session revocation, and pending-operation creation are serialized. A stale worker must not be able to reactivate an account or remove a newer worker's operation.
- Keep retry state in the existing application database. Do not introduce an external queue, new infrastructure, or an additional dependency.

Cleanup must be idempotent across retries and recovery after restart. Never reactivate an account during recovery. After mandatory deletion succeeds, remove the pending operation and all remaining account/authentication identifiers; retain no authentication tombstones, revoked-session hashes, or other identifying authentication records.

### Approved monitoring and alerting

Use structured backend logs and metrics, including worker heartbeat, to monitor failed attempts, pending-operation age, repeated failures, due-operation claim latency, lease recovery, and worker inactivity. Do not log tokens, Steam IDs, token hashes, account identifiers, or raw exception data containing sensitive information. Retain only minimal non-identifying operational logs for 30 days.

The approved Warning and Page conditions are:

| Alert | Trigger | Severity | Recommended response |
|---|---|---|---|
| Oldest pending deletion | Operation age exceeds 15 minutes | Warning | Inspect sanitized failure category, SQLite availability/locking, and worker heartbeat. Keep the account disabled and retries active. |
| Oldest pending deletion | Operation age exceeds 1 hour | Page | Restore worker/database health and inspect recovery without deleting the operation or reactivating the account. |
| Consecutive cleanup failures | One operation records at least 3 consecutive cleanup failures | Warning | Review sanitized failure category and cleanup dependencies; confirm backoff and lease renewal continue. |
| Consecutive cleanup failures | One operation records at least 5 consecutive cleanup failures | Page | Escalate to backend on-call and correct the persistent failure. Do not stop indefinite retries or mark deletion successful. |
| Worker heartbeat | No worker poll/heartbeat for more than 2 minutes (normal poll interval: 30 seconds) | Page | Restore the backend recovery worker, then verify its startup scan and heartbeat. Do not add a queue or dependency. |
| Due operation not claimed | More than 60 seconds since the operation became eligible for retry | Warning | Check worker heartbeat, SQLite write contention, due-query indexes, and claim errors. |
| Due operation not claimed | More than 5 minutes since the operation became eligible for retry | Page | Escalate and restore worker/database health; do not clear a valid lease manually. |
| Expired lease not recovered | More than 60 seconds since lease expiry without recovery | Warning | Inspect worker crashes, renewal writes, and fencing-generation checks; permit safe reclaim and idempotent retry. |
| Repeated lease expiry | Same operation experiences at least 2 lease expirations within 15 minutes | Page | Investigate recurring worker loss and stale-claim behavior; stale workers must never finalize. |

For due-operation latency, measure from `next_attempt_at_ms` for `retry_wait` rows or `lease_expires_at_ms` for expired `leased` rows. Alert conditions and local logs/metrics are approved. External monitoring delivery is a future option; no provider or integration is selected or authorized, and no new queue, service, or dependency is permitted.

### Initial transaction failure (approved)

The initial transaction atomically disables the account, revokes all active sessions, removes all session rows, advances the mock generation and creates the durable pending deletion operation. If it cannot commit, the entire transaction rolls back: no partial account deactivation or session revocation is allowed, no pending operation may be created outside the transaction, and no deletion processing may begin. Return HTTP `503 Service Unavailable` with:

```json
{
  "error": {
    "code": "deletion_not_started",
    "message": "Account deletion could not be started. Please try again."
  }
}
```

The client may safely retry. If commit outcome is uncertain, reconcile against persisted state before deciding whether a new operation is required. An `active` account with no pending operation means the transaction did not start successfully and a new deletion attempt may be considered. A `deleting` account with its pending operation means it committed; reuse that operation. A `deleting` account without its operation is inconsistent under Decision 24; apply Decision 25's fail-closed explicit reconciliation and existing generic server-error behavior, with no operation recreation or cleanup. Android must not infer deletion, terminate the current session, automatically retry, or initiate another deletion request. An absent account and absent operation means deletion is complete. Return HTTP `503 Service Unavailable` with the existing `deletion_status_unknown` response only if persisted state cannot be reliably determined:

```json
{
  "error": {
    "code": "deletion_status_unknown",
    "message": "Account deletion status could not be confirmed. Please try again later."
  }
}
```

When state is indeterminate, do not start a second operation or run cleanup without confirming the durable pending operation exists; do not claim deletion started or completed. This is distinct from `503 deletion_not_started` (confirmed rollback before deletion starts) and `503 deletion_incomplete` (the durable operation exists, but mandatory cleanup failed). The known `deleting`/no-operation inconsistency is not `deletion_status_unknown`.

### Final deletion commit uncertainty (approved)

If the backend cannot determine whether the final transaction removing the account and its pending deletion operation committed, return HTTP `503 Service Unavailable` with:

```json
{
  "error": {
    "code": "deletion_finalization_unknown",
    "message": "Account deletion completion could not be confirmed. Please try again later."
  }
}
```

Reconcile persisted state before any retry using the finalization-state table above. An absent account and absent operation means deletion is complete. A `deleting` account with its operation resumes recovery. A `deleting` account without its operation is the Decision 24 inconsistent state: apply Decision 25's fail-closed behavior, preserve status, never reactivate or recreate the operation, perform no cleanup/finalization, emit only a sanitized operational error, and require explicit reconciliation. Use existing generic server-error behavior; Android must not infer deletion, terminate the session, automatically retry, or initiate another deletion request. An `active` account with no operation is the normal state, not the inconsistent state; any new deletion must start through a new request and the initial atomic transaction. If state cannot be reliably determined, return the existing `503 deletion_finalization_unknown` contract. Never report successful deletion without confirmation, recreate the user, or retain authentication tombstones or identifying authentication records after success. This contract is distinct from `503 deletion_not_started`, `503 deletion_incomplete`, and `503 deletion_status_unknown`.

If persisting later retry metadata fails, the committed leased row remains recoverable after lease expiry. The M3 worker uses the approved operational thresholds and the persisted heartbeat.

## Phase 1A scope

Private/unavailable Steam Library behavior can be deferred to the future Library integration milestone. Authentication does not need to call Steam or retrieve a Library: Phase 1A can validate mandatory first-launch gating with the approved mock identity and leave authenticated users at a mock-only or not-yet-integrated state. Do not add a guest fallback. Real Steam/OpenID integration remains separately gated by explicit approval.

## Readiness and approvals

**Architectural readiness: M1 AND M2 IMPLEMENTED; M3 BACKEND MERGED AND VALIDATED.** Decisions 13–30 approve the SQLite account/authentication persistence model, mock authentication flow, login-attempt and handoff lifecycle, Equal Jitter retry schedule, four existing deletion error contracts, generic server-error handling for the inconsistent `deleting`/no-operation state, alert thresholds, local monitoring requirements, and distinct initial/final transaction reconciliation. The approved residual Steam-derived cleanup decision requires a separate recovery record, distinct from the account-deletion operation, without account or authentication identifiers and exclusively limited to residual Steam cleanup. Its exact non-identifying correlation and cleanup mechanism remains unresolved and requires separate explicit approval before implementation. Decision 24 confirms `active` with no operation is normal; `deleting` with no operation fails closed and requires explicit reconciliation. Decision 25 specifies generic server-error handling without a new deletion-specific status or code, and Android must not infer deletion, terminate the session, automatically retry, or initiate another deletion request. M1 local HTTPS is implemented and merged, and M2 mock authentication and core persistence (`0002_auth_persistence.sql`) are complete and merged; M3.3–M3.6 implement backend deletion and recovery. External monitoring integration, production hosting/certificate setup and live provider access require separate approval. The external alert-delivery provider remains intentionally unselected and is not required for the approved Phase 1A logs, metrics, and alert conditions.
