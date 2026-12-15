# ADR-005: Separate catalog, library, tracking, and user progress APIs

**Status:** Accepted, revised 2026-12-15 to align with ADR-004 and the approved cross-device guide-progress and Library-snapshot policies.

Guide/game catalog reads are distinct from authenticated Library, Tracking List, `steam_achievement_state`, sync, and `manual_achievement_state`/`guide_step_progress` operations. Every user-specific read/write checks account state and ownership. Use versioned typed responses, pagination where needed, stable error codes, and distinguish unsupported, private, unavailable, stale, empty, and failed data. A deleted account or request with an expired/revoked session is unauthorized and cannot start or continue sync work.

All examples use JSON over HTTPS. Bearer session tokens are sent only in the `Authorization` header. Errors use `{"error":{"code":"...","message":"..."}}`; cooldown errors may include `retry_at`. User-scoped mutations and sync requests use UUID idempotency/operation identifiers where stated.

## Terminology

Use the following terms consistently across architecture decisions, API contracts, database models, and Android implementation:

- `steam_achievement_state`: achievement state observed from Steam, including its availability and observation timestamp.
- `manual_achievement_state`: a user-entered annotation about an achievement. It is independent of Steam observations and never changes Steam completion.
- `guide_step_progress`: a user's completion state for an individual guide step, scoped to a specific guide version.

Do not use the generic term `manual_state` when referring to these distinct concepts. `steam_achievement_state`, `manual_achievement_state`, and `guide_step_progress` are separate data models and operations. Completing a guide step never automatically completes an achievement. Changing `manual_achievement_state` never modifies `steam_achievement_state` or `guide_step_progress`; Steam synchronization never overwrites either `manual_achievement_state` or `guide_step_progress`.

## Authentication

`POST /api/v1/auth/steam/login`

```json
{"state":"<random-state>","code_challenge":"<base64url-SHA256-verifier>","redirect_uri":"platinumtracker://auth/callback"}
```

```json
{"authorization_url":"<Steam authorization URL>","expires_at":"<UTC timestamp>"}
```

The callback is a browser redirect, not JSON. After backend validation, it redirects to `platinumtracker://auth/callback?code=<single-use-code>&state=<state>`. The app verifies `state`, then calls `POST /api/v1/auth/steam/exchange`:

```json
{"code":"<single-use-code>","code_verifier":"<original-random-verifier>"}
```

```json
{"access_token":"<opaque-token>","token_type":"Bearer","expires_at":"<UTC timestamp>","steamid64":"<decimal-string>"}
```

The handoff expires in two minutes and can be exchanged once. The opaque session expires 30 days after issue. `POST /api/v1/auth/logout` revokes the current session and returns `204 No Content`.

Account deletion must atomically transition the account to a non-active state before cleanup begins. Any concurrent or subsequent user-scoped request must observe the non-active state and be rejected. No new sync dispatch or guide-progress operation may be accepted after this transition. Do not retain or anonymize these records. These deletions complete before either `204` or `202` is returned. Steam-derived cleanup may return `202` with `status: "deletion_pending"` and `deletion_due_by` if it must retry at startup/hourly; complete it within 30 days. Once deletion begins, reject all requests, including delayed offline progress operations, with `401 account_deleted`; no session remains usable. Logout revokes only the current application session and preserves the account and its stored data; session expiration does not trigger account deletion. The MVP has no separate account or Steam disconnect operation.

The authentication contract defines the intended Steam authentication flow. Whether authentication is mandatory before accessing the application, including whether guest mode is permitted, remains subject to the explicit product decision recorded in PROJECT_SPEC.md §14.6.

## Complete accessible Library

`GET /api/v1/library?snapshot_id=<optional>&cursor=<optional>&limit=<optional>` (authenticated) returns the complete accessible owned Library, independently of tracking membership:

```json
{
  "data_status":"available",
  "items":[
    {
      "app_id":620,
      "name":"Portal 2",
      "playtime_minutes":120,
      "last_played_at":null,
      "artwork_url":null,
      "support_status":"supported",
      "support_label":null
    },
    {
      "app_id":123456,
      "name":"Example game",
      "playtime_minutes":0,
      "last_played_at":null,
      "artwork_url":null,
      "support_status":"unsupported",
      "support_label":"Not yet supported"
    }
  ],
  "next_cursor":null,
  "snapshot_id":"<uuid>",
  "synced_at":"<UTC timestamp>",
  "snapshot_is_stale":true,
  "last_refresh":{
    "outcome":"failed",
    "data_status":"private",
    "checked_at":"<UTC timestamp>"
  }
}
```

`GET /api/v1/library` returns the latest persisted snapshot and never calls a Steam provider. `data_status`, `items`, `snapshot_id`, and `synced_at` describe that last successful snapshot; `last_refresh` describes the most recent attempt separately. If refresh fails, is private, or unavailable, preserve the prior snapshot and ID, set `snapshot_is_stale: true`, and expose its timestamp and failed-attempt state. A successful refresh creates a new snapshot ID and sets `snapshot_is_stale: false`, even when contents are unchanged. When no snapshot has ever succeeded, return `snapshot_id: null`, `items: null`, `synced_at: null`, and `snapshot_is_stale: null`; never invent an empty Library.

The snapshot ID is stable across its pages; a cursor is bound to that snapshot. The sync response returns the latest successful snapshot ID; after an app-open sync, Android fetches `/library` and verifies that the returned ID matches. This read does not trigger or duplicate Steam synchronization.

The client supplies the sync response's `snapshot_id` when fetching pages. If another accepted sync has replaced that latest snapshot before the fetch completes, return `409 snapshot_changed` with the current ID; the client restarts the GET using that ID without repeating `POST /sync`. A cursor without its matching current snapshot ID is rejected. This keeps pagination consistent without requiring an extra Steam request.

The persisted snapshot's `data_status` is `available`; `items: []` means that successful snapshot was empty. `last_refresh.data_status` is `available`, `private`, or `unavailable`, and `last_refresh.outcome` uses `success`, `failed`, `timed_out`, or `not_processed`. Transport/API failures use the error envelope while preserving the previous snapshot. A private/unavailable refresh does not erase the last successful accessible Library.

`support_status` is `supported` or `unsupported` and is separate from ownership, schema availability, player-state availability, and sync outcome. In this MVP, only Portal 2 (620), Stardew Valley (413150), Hades (1145360), and Terraria (105600) are supported for achievement and achievement-guide features. Other accessible owned games remain visible with the exact user-facing label `Not yet supported`. Any owned Library game may be added to Tracking, including unsupported games. Unsupported games cannot synchronize achievements or access achievement guides; their tracking membership never triggers a Steam call. Expand support gradually by updating the supported-catalog registry.

## Public game and achievement catalogs

`GET /api/v1/games` lists the fixed supported pilot catalog in order: 620, 413150, 1145360, 105600. The current implementation is fixture-backed; `data_source: "fixture"` does not imply Steam verification, ownership, or live support. `GET /api/v1/games/{app_id}` returns the same game fields. A game outside the supported catalog returns `404` with `error.code: "game_not_supported"`; an invalid/unknown identifier may return `game_not_found`.

`GET /api/v1/games/{app_id}/achievements/catalog` is public and definition-only. It returns pilot fixtures only, marked `data_source: "fixture"` and `schema_status: "fixture"`; it never includes user `steam_achievement_state`, `manual_achievement_state`, or `guide_step_progress`. Items contain `api_name`, `display_name`, `description`, nullable `icon_url`, `hidden`, `display_order`, and optional DLC origin metadata when available. Unsupported games do not return an achievement catalog.

For this MVP, unsupported games also have no achievement-guide access. `GET /api/v1/games/{app_id}/guides` and the detailed achievement-guide read return `404 game_not_supported` for an unsupported App ID.

`GET /api/v1/games/{app_id}/achievements` (authenticated, owned and supported game) returns independent `steam_achievement_state` and `manual_achievement_state`; neither is `guide_step_progress`. Manual achievement mutation routes also require a supported App ID; unsupported games do not expose achievement state or manual achievement tracking.

```json
{
  "schema_status":"available",
  "player_state_status":"available",
  "achievements":[
    {
      "api_name":"ACHIEVEMENT_API_NAME",
      "name":"Example",
      "description":"Example description",
      "icon_url":null,
      "origin":{"kind":"base_game","dlc_app_id":null},
      "steam_achievement_state": {"status": "unlocked","unlock_time": null, "observed_at": "<UTC timestamp>"},
      "manual_achievement_state": { "status": "completed","note": null,"updated_at": "<UTC timestamp>"}
    }
  ],
  "steam_completion":{"unlocked":1,"total":1,"percent":100.0},
  "last_successful_sync_at":"<UTC timestamp>"
}
```

`steam_achievement_state.status` is `unlocked`, `not_unlocked`, or `unknown`. Use `not_unlocked` only when a successful, complete Steam response establishes that state. `schema_status` and `player_state_status` describe provider data independently. Steam completion is `null` unless the complete supported-game schema and player state are available; never count unknown entries as locked. Where the source provides DLC origin, preserve it. The product denominator includes all known base-game and DLC achievements, including DLC the user may not own; if full definitions/player state cannot be established, return unknown completion rather than a misleading percentage. A game with no Steam achievements has no achievement percentage. `support_status` remains distinct from these provider states.

## Tracking List

The Library and Tracking List are separate, user-specific resources. The Tracking List may contain any owned Library entry, including entries whose `support_status` is `unsupported`. Show those entries as `Not yet supported`; they cannot synchronize achievements or access achievement guides.

- `GET /api/v1/me/tracked-games` returns tracked App IDs in user-selected display order, with `support_status` and `added_at`.
- `PUT /api/v1/me/tracked-games/{app_id}` adds any owned Library entry idempotently and returns its tracking state/order. It does not itself execute Steam calls. After adding a supported game, the client requests `trigger: "tracking_added"` through `/sync`; adding an unsupported game starts no sync request.
- `DELETE /api/v1/me/tracked-games/{app_id}` removes the membership and returns `204`. It does not delete Library data, `steam_achievement_state`, `manual_achievement_state`, or `guide_step_progress`. In-flight behavior follows ADR-004.
- `PUT /api/v1/me/tracked-games/order` accepts the ordered list of currently tracked App IDs and returns the canonical order. Reject duplicate IDs, unowned IDs, or lists that do not match the user's current tracked set.

All routes require an active authenticated account and enforce ownership against the accessible Library. Tracking membership for an unsupported game is allowed, but does not confer achievement or achievement-guide support.

## Steam synchronization

`POST /api/v1/sync` requires an `Idempotency-Key` UUID. It runs synchronously within the 30-second budget except that an identical in-flight request may return `202` with the active run/status URL.

App-open request:

```json
{"trigger":"app_open","app_id":null,"bypass_cooldown":false}
```

Targeted requests:

```json
{"trigger":"tracking_added","app_id":620,"bypass_cooldown":false}
```

```json
{"trigger":"manual","app_id":620,"bypass_cooldown":true}
```

`trigger` is `app_open`, `tracking_added`, or `manual`; there is no `background` trigger. `app_id` must be `null` for `app_open` and exactly one App ID for the two targeted triggers. `tracking_added` is sent only after the game is added to the Tracking List and only for a supported game. Targeted requests require the game to be owned, tracked, and supported; invalid requests are rejected before creating a run (`404 game_not_owned`, `409 game_not_tracked`, or `409 game_not_supported`). Adding an unsupported game is valid Tracking behavior but causes no Steam request. A manual cooldown bypass is allowed once per user per 15-minute window; app-open and tracking-add triggers cannot bypass. A cooldown-rejected tracking addition remains persisted and is included in the next eligible app-open run.

An app-open run refreshes and persists the accessible Library first, then achievement state for tracked supported games only. If the Library refresh is private, unavailable, or fails, preserve the last successful snapshot and use it to verify ownership; do not dispatch calls for games whose ownership cannot be verified from a successful snapshot. If no successful snapshot establishes ownership, report the planned game item as `not_processed` with `ownership_unverified`. A successful new snapshot that does not contain a tracked game makes that game ineligible for achievement dispatch. The response includes the latest successful `library_snapshot_id` (or `null` if none exists). The Android client then calls `GET /api/v1/library`, which returns that persisted snapshot and makes no Steam calls. Targeted requests do not refresh the Library; their response includes the current snapshot ID for reference.

```json
{
  "run_id":"<id>",
  "status":"partially_completed",
  "started_at":"<UTC timestamp>",
  "finished_at":"<UTC timestamp>",
  "next_sync_at":"<UTC timestamp>",
  "library_snapshot_id":"<uuid>",
  "library":{
    "requested":true,
    "outcome":"success",
    "data_status":"available",
    "error_code":null
  },
  "games":[
    {"app_id":620,"outcome":"success","updated_count":4,"error_code":null},
    {"app_id":413150,"outcome":"not_processed","updated_count":0,"error_code":"sync_budget_exceeded"}
  ]
}
```

`running` is a transient status. Final global run statuses are `completed` (every planned item succeeded), `partially_completed` (at least one item succeeded and at least one failed, timed out, or was not processed), and `failed` (no planned item succeeded). Each planned item—the Library refresh when requested and each eligible game's achievement sync—has an independent outcome: `success`, `failed`, `timed_out`, or `not_processed`. `library.data_status` separately reports `available`, `private`, or `unavailable`; an unavailable/private result has item outcome `failed` and an explanatory `error_code`. For targeted requests `library.requested` is `false`, no Library item is planned, and `library_snapshot_id` is the current persisted ID or `null`. For targeted sync requests (`tracking_added` and `manual`), when `library.requested` is `false`, the `library.outcome`, `library.data_status`, and `library.error_code` fields must all be `null`. No Library refresh was requested or planned, so these fields must not imply a successful, failed, or unavailable Library operation. `library_snapshot_id` continues to contain the current persisted snapshot ID, or `null` if no successful snapshot exists.

Apply the 30-second overall budget, 5-second timeout per Steam call, at most one transient retry, per-user in-flight lock, idempotency behavior, and 15-minute per-user cooldown described in ADR-004. The budget includes Library refresh. Stop dispatching at the deadline, retain completed results, and report unattempted work as `not_processed`. A cooldown rejection returns `429` with `error.code: "sync_cooldown"` and `retry_at`. A same-key/different-payload replay returns `409 idempotency_conflict`; a conflicting in-flight request returns `409 sync_in_progress`; an identical active request may return `202` with the active run and status URL. App-open always plans a Library refresh, including when no supported games are tracked. Targeted requests must resolve to one supported tracked game. No accepted run has zero planned work; invalid/no-op requests are rejected and do not produce a success-shaped run.

`GET /api/v1/sync/status/{run_id}` returns the current/final run for its owner and an active account. Check account status before replaying idempotency results. Recheck Tracking/support status before each provider dispatch. A removed game with an already-issued call may have that call finish; no subsequent call is dispatched. If a call is stopped by timeout, use item outcome `timed_out`; unstarted work after untracking or account deletion is `not_processed`. Global final status is derived only from item successes/failures as defined above; cancellation is not a separate global status.

## Manual achievement state

`PUT /api/v1/me/games/{app_id}/achievements/{api_name}/manual` sets the user's `manual_achievement_state` annotation; `DELETE` clears it. These operations never change `steam_achievement_state`, Steam completion, or `guide_step_progress`.

```json
{"status":"completed","note":"<optional user note>"}
```

## Cross-device manual guide-step progress

The authenticated detailed guide read returns guide content and the user's canonical `guide_step_progress` together. `GET /api/v1/achievements/{app_id}/{api_name}/guide?version=<optional>` returns the currently published version when omitted, or the requested retained version, and every step with progress:

```json
{
  "guide_id":"<id>",
  "guide_version":2,
  "steps":[
    {
      "step_id":"<id>",
      "content":"<reviewed guide step>",
      "progress":{
        "completed":true,
        "server_updated_at":"<UTC timestamp>",
        "server_sequence":8
      }
    },
    {
      "step_id":"<id>",
      "content":"<reviewed guide step>",
      "progress":{
        "completed":false,
        "server_updated_at":null,
        "server_sequence":0
      }
    }
  ]
}
```

The response property `steps[].progress` is intentionally retained for API compatibility and represents that step's canonical `guide_step_progress`; it is not achievement state. Include this property for every step so a newly authenticated device can reconstruct current state without fetching operation history. A guide without a matching progress record reports `completed: false`, `server_updated_at: null`, and `server_sequence: 0`. A read for an unsupported game's achievement guide is rejected with `404 game_not_supported`.

`PUT /api/v1/me/guides/{guide_id}/versions/{guide_version}/steps/{step_id}/progress` is authenticated and requires an `operation_id` UUID unique per user:

```json
{"operation_id":"<uuid>","completed":true}
```

The server binds the operation ID to the complete request identity: `(user_id, guide_id, guide_version, step_id, completed)`. Repeating the same ID with the same identity and payload returns the originally stored result without applying it again. Reusing the ID with a different identity or payload returns `409 idempotency_conflict`. The client does not send a conflict-resolution timestamp.

The server is the source of truth. In one transaction, assign a UTC `server_received_at` timestamp and a monotonically increasing `server_sequence` for that user and exact guide/version/step identity. Resolve competing updates by timestamp first; if timestamps are equal, the higher server sequence wins. Never trust device clocks or client-provided timestamps. Return the canonical result:

```json
{
  "operation_id":"<uuid>",
  "operation_received_at":"<UTC timestamp>",
  "operation_sequence":9,
  "guide_id":"<id>",
  "guide_version":2,
  "step_id":"<id>",
  "canonical_progress":{
    "completed":true,
    "server_updated_at":"<UTC timestamp>",
    "server_sequence":9
  }
}
```

The operation receipt fields identify the accepted write. The response property `canonical_progress` is intentionally retained for API compatibility and contains the winning `guide_step_progress` after applying timestamp/sequence ordering; it may reflect a prior operation when the incoming write loses Last Write Wins. Persist current `guide_step_progress` separately from `steam_achievement_state`, `manual_achievement_state`, detailed `GuideProgressOperationHistory`, and minimal `GuideProgressIdempotency` records. The three state types are independent: neither guide-step completion nor changing a manual achievement annotation changes `steam_achievement_state`, and Steam synchronization never overwrites `manual_achievement_state` or `guide_step_progress`. Current `guide_step_progress` is the source for guide reads and remains while the account is active. Retain detailed operation history for 90 days from server receipt, automatically deleting older history; it supports audit/recovery and is not canonical `guide_step_progress`.

For each accepted operation, atomically persist one minimal idempotency record keyed by `(user_id, operation_id)`. It contains only the user and operation identity `(guide_id, guide_version, step_id, completed)`, the original operation receipt timestamp/sequence, the original canonical progress result (including its timestamp/sequence), and the response-contract version needed to reproduce the original response. It contains no device/IP details, free-text notes, or unrelated request metadata. Retain this record for the lifetime of the account; expiration or deletion of detailed history must not expire idempotency protection.

On receipt, authenticate the account and look up `(user_id, operation_id)` before applying any write. If a record exists and the complete request identity/payload matches, return the original stored result exactly, even if the detailed history has expired or later operations changed canonical progress; do not apply the operation again. If the ID exists with a different identity or payload, return `409 idempotency_conflict`. Only an unseen ID may be applied and recorded. Serialize concurrent attempts for the same key or enforce an atomic unique key; after a uniqueness conflict, reread and compare the stored request before returning. Never apply the same operation twice. IDs cannot be reused during the account's lifetime.

Offline clients store operations in a local outbox and retain each until the server acknowledges it. On account deletion, clear the initiating device's pending outbox. Other offline devices cannot be remotely erased; after they learn of account revocation or submit a delayed operation, the server rejects it with `401 account_deleted` and the client must delete it locally, not retry it. Such operations are never accepted after revocation and must never trigger Steam calls.

Progress is strictly scoped to `(guide_id, guide_version, step_id)`. A new guide version starts with uncompleted progress; old-version progress remains associated only with that version and can be retrieved only with that version's guide content. Do not copy progress to a revised version automatically. Any future explicit step mapping/carry-forward is a separate editorial/product decision.

On account deletion, disable the account and revoke all sessions first, then delete `manual_achievement_state`, canonical `guide_step_progress`, detailed history, all minimal idempotency records, and server-side pending guide-progress operations without retention or anonymization. These deletions complete before returning either `204` or `202`. A `202 deletion_pending` response may cover remaining Steam-derived cleanup only. The deleted account remains unusable, and any delayed offline operation is rejected rather than recreated.

Minimal idempotency records necessarily accumulate with accepted operations while an account remains active. Keep one compact record per unique operation ID, store only the identity and original result fields specified above, and do not impose an arbitrary expiry or discard records to control growth. Before deployment, estimate storage using measured operation rates and row sizes; monitor per-account and aggregate record counts/storage, alert against capacity-based operational thresholds, and select any request-rate controls based on measured capacity. Pre-acceptance throttling must not acknowledge or discard a queued offline operation; the client retains it until a definitive server acknowledgement.

## Decision history and acceptance

This revision replaces the prior `/api/v1/me/settings/background-sync` consent endpoints and the `background` sync trigger. There is no periodic/automatic background Steam sync. ADR-004 records the superseded behavior and the new trigger/budget policy. This revision also defines snapshot retrieval, final run/item outcomes, cross-device progress reads, and account-deletion behavior. The approved retention policy separates 90-day detailed operation history from account-lifetime minimal idempotency records, allowing exact replay after history expiry. Offline guide-progress delivery is independent from Steam synchronization and never initiates provider calls.

Contract tests must cover: complete Library versus Tracking List; `Not yet supported` display and tracking permission for non-pilot owned games; no provider dispatch or achievement-guide access for unsupported games; app-open, track-add, and per-game trigger scope; snapshot persistence/retrieval without duplicate provider calls; cooldown and manual bypass; budget, retries, lock/idempotency and global/item outcomes; untracking during a run; independent `steam_achievement_state`, `manual_achievement_state`, and `guide_step_progress`; progress reads on a new device; operation identity/replay, exact replay after detailed history expiry, conflicting ID reuse, server timestamp/sequence ordering, version isolation, 90-day history deletion without idempotency loss, account deletion of all user-specific records, and rejection of delayed offline operations. Phase 1 remains fixture-only and does not authorize live provider requests.
