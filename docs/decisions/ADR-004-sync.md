# ADR-004: Sync is idempotent and best-effort

**Status:** Accepted

Periodic WorkManager sync requires explicit opt-in and is disabled by default. The settings toggle revokes consent immediately, cancels scheduled work, and the backend rejects later background-triggered requests. App-open sync and user-requested manual sync remain available without background-sync consent. `POST /sync` is synchronous and returns a run ID with per-game outcomes.

When `app_id` is omitted, sync refreshes the accessible library first, then achievements for owned pilot App IDs only, in the documented order: 620, 413150, 1145360, 105600. A request may instead name exactly one owned `app_id` for an explicitly selected game, including a non-pilot title; it refreshes only that game and does not refresh the library or fan out. Use cached shared schemas where available. Stop dispatching work at the 30-second overall budget and report completed, timed-out, and not-processed items, including the library outcome.

Allow one in-flight sync per user, enforced by a database-backed per-user lock. Check account status and background consent before examining or replaying an idempotency key. Every request carries an `Idempotency-Key` UUID. Repeating the same key and payload returns the same run/result; reusing a key with a different payload returns `409 idempotency_conflict`. A concurrent request with the same payload but a different key returns `202` with the active `run_id` and status URL; a concurrent request with a different payload returns `409 sync_in_progress` with the active `run_id`. Neither starts duplicate work. Apply a 15-minute per-user cooldown measured from each accepted run; app-open and background requests observe it. Permit one explicit Sync Now bypass per cooldown window; accepting it starts a new window. Reject further bypasses with the next eligible sync time.

Use a 5-second timeout per Steam call and at most one retry for transient failures. Overall status is `complete`, `partial`, `timed_out`, or `cancelled`; per-game outcomes make failed, timed-out, unavailable, cancelled, and not-processed work explicit. Cache shared schemas separately from per-user progress and report last successful refresh.

**Consequence:** Define cache lifetimes before implementation. Manual state is never overwritten. Background consent and the in-flight lock are checked before each Steam call; revoking background consent cancels only queued/in-flight background sync, while disconnect cancels all sync and prevents subsequent Steam calls. The MVP does not need a queue service.

**Validation gate:** Phase 1 exercises sync through mocked Steam fixtures only. Live Steam API requests or external-account connections require explicit human approval, and real provider integration waits for approved validation results.
