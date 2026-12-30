# ADR-004: User-triggered Steam sync is idempotent and best-effort

**Status:** Accepted, revised 2026-12-15. This revision supersedes the earlier periodic-sync policy and aligns with the approved run/item outcome contract; see Decision history.

**M4.2.1 amendment — M42-04–06 (approved).** Persist explicit reactivation before requesting sync. Enforce five active slots transactionally. When full, the player chooses which game to pause. Dispatch sequentially, prioritizing never-synchronized games, then oldest attempt, then Tracking order. A manual bypass starts a new 15-minute window with the bypass already consumed. At quota exhaustion, degrade without queuing automatic Steam work. The daily counter is persistent and global, including retries. Warn at 50,000 calls, alert at 75,000 and suspend new Web API calls at 90,000. Validate the accounting window and specify degraded responses before use. Preserve existing per-user budgets, deadlines, snapshots and idempotency.

Shared schemas start with 24 hours of validity. Refresh only inside authorized synchronization. Never create a verified milestone from an expired or incomplete schema. See the [Steam decision record](../real-steam-integration-proposal.md#8-approved-decisions-and-specification-gates).

**M4.1.2 amendment — T02 (approved).** This replaces the broader app-open selection and unsupported membership policy. Reactivation requests a targeted refresh subject to the same bounds as addition. Its wire representation is open. See the [product decision register](../../PRODUCT_VISION.md#6-approved-technical-decisions).

## Decision

Steam synchronization is user-triggered. Periodic, scheduled, or other background Steam synchronization is not permitted; no background-sync consent setting or Steam WorkManager job exists.

The backend refreshes and persists the complete accessible Steam Library separately from achievement synchronization. Full achievement and achievement-guide support is initially limited to Portal 2 (620), Stardew Valley (413150), Hades (1145360), and Terraria (105600). Other accessible owned games remain visible with the user-facing label **Not yet supported**. Only supported owned games may be tracked. Unsupported games have no achievement sync or guides. Support is determined by the supported-catalog registry, not Library visibility.

Supported Steam triggers are:

1. **App open:** refresh the accessible Library, then synchronize achievements only for active supported games.
2. **Tracking addition or reactivation:** after persistence request a refresh for that one supported game. Unsupported games cannot be added.
3. **Per-game refresh:** synchronize only the selected game, which must be owned, tracked, and supported; do not refresh the Library or fan out.

Manual refresh is allowed in every tracked state without changing state or consuming a slot.

The request for a supported addition or reactivation sync is subject to the per-user cooldown. If rejected by cooldown, keep the Tracking List change; report `sync_cooldown`. A later eligible app-open sweep or explicit refresh is the only retry mechanism. This is not a background job or deferred server queue.

An accepted app-open run refreshes and persists a Library snapshot. Each successful refresh receives a new `snapshot_id`, including when the contents are unchanged. The sync response returns the latest successful `snapshot_id`; the Android client uses it to fetch the persisted snapshot from `GET /api/v1/library`. That GET never calls Steam. If refresh fails, preserve the prior snapshot and its ID and expose its stale timestamp/state.

Before every new achievement call, including retries, recheck account, ownership, support, membership and trigger eligibility. Apply the active-state requirement to app-open selection and check that targeted additions or reactivations are still eligible. Manual requests remain eligible while paused or archived. Removal prevents new calls. Continue other games. Never recreate or reactivate membership. After pause, archive or removal an already-issued call may finish and its observed result may be stored with its observation time, provided account deletion has not begun. Once account deletion begins, do not start further provider calls or persist or process any results from in-flight calls. Unfinished work is reported as `not_processed`. Account deletion takes precedence over all synchronization work.

## Time, rate, and concurrency safeguards

- Each accepted run has a 30-second overall budget, including Library refresh and achievement calls.
- Each Steam call has a 5-second timeout and at most one retry for a transient failure. Start a retry only if it can fit within the remaining overall budget.
- Allow one active sync run per user, enforced by a database-backed lock. Coalesce identical in-flight work where possible; do not launch duplicate provider calls.
- Every request carries an `Idempotency-Key` UUID. Repeating the same key and payload returns the same run/result; reusing the key with a different payload returns `409 idempotency_conflict`. Concurrent identical payloads with different keys return `202` with the active run/status URL; a conflicting payload returns `409 sync_in_progress`.
- Retain the 15-minute per-user cooldown from each accepted run. App-open and addition/reactivation requests observe it. One explicit per-game refresh may bypass the cooldown per user per window; accepting the bypass restarts the 15-minute window with the bypass already consumed. Further bypasses are rejected with the next eligible time. A cooldown rejection starts no provider work and returns `429 sync_cooldown` with `retry_at`.
- Apply backend Steam rate limits in addition to the product cooldown. Preserve completed results on failure; do not hide errors or convert them into a successful-looking empty result.

## Large Tracking Lists and outcomes

At the start of an app-open run, snapshot the user's tracked games and select only active supported pilot entries. Dispatch sequentially at first. Prioritize never-synchronized games, then oldest attempt, then Tracking List order. This scheduling order is internal and does not change the user's displayed order. Persist attempt times so successive app-open runs make progress without a separate queue.

`running` is a transient status. Final run statuses are:

- `completed`: every planned work item succeeded.
- `partially_completed`: at least one item succeeded and at least one item failed, timed out, or was not processed.
- `failed`: no planned work item succeeded.

Each planned item—the Library refresh when requested, and each eligible tracked supported game's achievement sync—has an independent outcome: `success`, `failed`, `timed_out`, or `not_processed`. A private/unavailable Library result is an item `failed` outcome with a distinct `data_status`/error code; it never replaces the last successful snapshot. A call exceeding its timeout is `timed_out`; unstarted work at the 30-second deadline or after account deletion is `not_processed`. Unsupported or untracked games are not planned items and are never dispatched. Invalid targeted requests are rejected before creating a run.

App-open always plans a Library refresh, including when no supported games are tracked. A valid targeted request plans exactly one supported-game item. Therefore an accepted run never has zero planned items; invalid or no-op targeted requests return an error without a success-shaped run. Cooldown rejections likewise create no run.

Stop dispatching at the 30-second deadline and retain completed results. The only retry mechanism for failed or not-processed work is a later app open or explicit refresh. Removing a game mid-run does not retroactively invalidate an already completed or already-issued call, but no later call may be dispatched for it.

## Consequences

- Preserve stale `steam_achievement_state` observations and their successful synchronization timestamps. Steam synchronization never overwrites `manual_achievement_state` or `guide_step_progress`. The app remains usable offline within T06 session limits or when Steam is unavailable and identifies stale information.
- Cache shared achievement schemas separately from per-user Steam observations.
- Offline `guide_step_progress` delivery is independent and must never trigger Steam calls.
- Keep synchronization synchronous in the existing API process; this ADR does not add a queue service.
- Phase 1 uses mocked provider responses only. This decision does not authorize API-key creation, external-account connection, live Steam/OpenID requests, or guide-source access.

## Decision history

The previous accepted version required opt-in, disabled-by-default periodic WorkManager sync and specified an unscoped Library refresh followed by achievements for the owned pilot games; an explicit single-game request could also target a non-pilot game. This revision replaces those sync rules with user-triggered sync, the four-game achievement-support boundary, and explicit final run/item outcomes. Its timeout, retry, idempotency, lock, cooldown, and stale-data safeguards are retained and adapted. The prior text remains available in repository history.

## D87–D91 — Phase 2B boundary

[Mock Tracking](ADR-005-api-contract.md#tracking-list) never calls sync, even after addition or explicit reactivation. It neither simulates observations nor consumes cooldowns. Retained membership alone never authorizes provider access. This exception is limited to the synthetic slice. After M42-08 gates and separate approval, T02 and M42-06 still require a targeted refresh after persistence, eligibility at dispatch and the existing in-flight and deletion protections. Live reactivation encoding remains open.
