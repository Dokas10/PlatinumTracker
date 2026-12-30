# ADR-005: Separate catalog, library, tracking, and user progress APIs

**Status:** Accepted, revised 2026-12-15 to align with ADR-004, the approved cross-device guide-progress and Library-snapshot policies, Decisions 26–29 for authentication callbacks, persistence, retention and attempt errors, Decision 30 for the mock authorization endpoint, and the approved durable account-deletion persistence, retry, finalization, error, monitoring, and Decisions 24–25 account-state reconciliation contracts.

**M4.2.1 amendment — M42-01–03 and M42-05–07 (approved).** Resolve ownership from the authenticated internal UUID. Keep existing mock payloads scoped to mock mode. The Steam identity representation, callback binding and replay storage still require specification. Enforce ADR-003's hybrid D51 barriers before issuing real sessions. See the [Steam decision record](../real-steam-integration-proposal.md#8-approved-decisions-and-specification-gates).

**M4.1.2 amendment — T01–T06 (approved).** The revised eligibility and offline session rules below supersede the former Tracking and invalid-token behavior. Existing payload examples describe established fields. D87–D91 below specify synthetic Tracking transitions and capacity. Live reactivation sync mapping and milestone storage remain separate. See the [product decision register](../../PRODUCT_VISION.md#6-approved-technical-decisions).

Guide/game catalog reads are distinct from authenticated Library, Tracking List, `steam_achievement_state`, sync, and `manual_achievement_state`/`guide_step_progress` operations. Every user-specific operation checks account state and ownership of the affected records. D90 distinguishes record ownership from current game ownership. Use versioned typed responses, pagination where needed, stable error codes, and distinguish unsupported, private, unavailable, stale, empty, and failed data. Unknown, expired, or revoked session tokens return HTTP `401` with `error.code: "invalid_session"` and cannot start or continue user-scoped work.

All examples use JSON over HTTPS. Bearer session tokens are sent only in the `Authorization` header. Errors use `{"error":{"code":"...","message":"..."}}`; cooldown errors may include `retry_at`. User-scoped mutations and sync requests use UUID idempotency/operation identifiers where stated.

## Terminology

Use the following terms consistently across architecture decisions, API contracts, database models, and Android implementation:

- `steam_achievement_state`: achievement state observed from Steam, including its availability and observation timestamp.
- `manual_achievement_state`: a user-entered annotation about an achievement. It is independent of Steam observations and never changes Steam completion.
- `guide_step_progress`: a user's completion state for an individual guide step, scoped to a specific guide version.

Do not use the generic term `manual_state` when referring to these distinct concepts. `steam_achievement_state`, `manual_achievement_state`, and `guide_step_progress` are separate data models and operations. Completing a guide step never automatically completes an achievement. Changing `manual_achievement_state` never modifies `steam_achievement_state` or `guide_step_progress`; Steam synchronization never overwrites either `manual_achievement_state` or `guide_step_progress`.

## Authentication

**D58–D60 — Android session and cleanup.** Use [ADR-003](ADR-003-auth-session.md#android-session-and-mock-login-d56d59) for validated UUID binding and local expiry. The wire contracts below remain unchanged.

**D60.** Logout warns about pending changes, clears the local credential and reconstructible personal cache, and preserves preferences and protected pending operations. Offline logout cannot confirm server revocation. A bare 401 ends the session and suspends delivery until the original UUID is validated. It does not establish deletion. Confirmed deletion clears the account's local records and pending work. A 503 `deletion_incomplete` clears the session and queue without claiming completion. Only confirmed `deletion_not_started` permits a safe new attempt. Preserve initial and final uncertainty separately and require reconciliation before another attempt. Never infer success, recreate an account or replay pending changes under another UUID.

**Phase 1C implementation.** Before DELETE, Android removes the pending login attempt and records an encrypted interruption marker with the original session. Ambiguous transport failures, the two uncertain responses and generic server errors block access, callbacks and further requests for deletion. There is no client reconciliation endpoint. Preserve the session for explicit reconciliation without treating it as proof of access. A confirmed rollback requires session verification and fresh confirmation. After 204, a temporary UUID-only cleanup record allows idempotent preference erasure across restarts without repeating DELETE. Remove the record on completion. Mock M3 does not emit 202.

Android applies [D86](ADR-003-auth-session.md#d86--durable-android-logout-approved) to local credential invalidation and Library cleanup. The three local outcomes do not change HTTP contracts. A previous interrupted session check cannot grant offline access until validated online. Preserve protected pending operations under D60.

`POST /api/v1/auth/steam/login`

```json
{"state":"<random-state>","code_challenge":"<base64url-SHA256-verifier>","redirect_uri":"platinumtracker://auth/callback"}
```

```json
{"attempt_id":"<non-authorizing-attempt-reference>","authorization_url":"<local HTTPS mock authorization URL>","expires_at":"<UTC timestamp>"}
```

The backend mock authorization endpoint is `GET /api/v1/auth/mock/authorize?attempt_id=<non-authorizing-attempt-reference>`. It is distinct from the Android custom-scheme callback, `platinumtracker://auth/callback?attempt_id=<non-authorizing-attempt-reference>`; the latter is a redirect destination, not a backend authorization endpoint. A bare Android callback is also valid. Neither URL includes an authorization code, handoff credential, PKCE verifier, bearer token, or other authentication credential. Android submits the attempt reference and verifier to the backend session-exchange endpoint, `POST /api/v1/auth/steam/exchange`, over verified HTTPS:

```json
{"attempt_id":"<non-authorizing-attempt-reference>","code_verifier":"<original-random-verifier>"}
```

```json
{
  "access_token": "<opaque-random-token>",
  "token_type": "Bearer",
  "expires_at": "<UTC timestamp>",
  "identity_source": "mock",
  "mock_subject": "fixture-user-001",
  "steamid64": null
}
```

`identity_source` explicitly identifies the authentication provider. In Phase 1, the mock exchange uses `identity_source: "mock"` and `mock_subject` identifies the synthetic fixture identity. `steamid64` must be `null` for mock identities; never fabricate or derive a SteamID64 for them, and never present them as real Steam accounts. A future real Steam provider may use `identity_source: "steam"` with a genuine decimal SteamID64 only after separate human approval.

Each `POST /api/v1/auth/steam/login` creates a login attempt that is valid for 10 minutes from creation. The server validates expiry throughout authorization, callback/completion, and exchange; an expired attempt cannot be authorized, completed, or exchanged. The client must start a new login attempt. Client-side timers are informational only and are not authoritative. The backend stores a SHA-256 hash of `state` and the PKCE challenge, never the verifier.

Expired login-attempt records are retained for 24 hours after their expiry, then purged. Retention never extends authentication validity. Under Decision 29, retained-expired, unknown, and purged attempts all use the same HTTP `410 Gone` response below, with no attempt-existence disclosure. Do not introduce another error code or use HTTP `401 invalid_session` for an attempt error. Android abandons the current attempt and starts a new one; it must not clear an existing authenticated session because of this response. Periodic server-side cleanup removes consumed or expired handoffs and attempts after their retention period; authentication requests also perform cleanup opportunistically.

If authorization, callback/completion, or exchange is attempted for an expired retained attempt, or the attempt ID is unknown or has been purged, return this same HTTP `410 Gone` response:

```json
{
  "error": {
    "code": "login_attempt_expired",
    "message": "The authentication attempt has expired. Please start again."
  }
}
```

The expired attempt cannot be reused. Android abandons it and requires a new authentication attempt, without clearing an existing authenticated session because of this response. Server-side expiry is authoritative. This response is distinct from HTTP `401` with `error.code: "invalid_session"`, which applies to an unknown, expired, or revoked authenticated session token; `401` is not proof that an account was deleted. Return the same `410` contract for unknown and purged attempts so the response does not disclose whether an attempt existed.

The authentication handoff is separate from the login attempt: it expires two minutes after creation and can be consumed once. Android submits `attempt_id` plus the PKCE verifier over verified HTTPS; the backend validates both against the login-attempt record and atomically consumes the handoff. The access token is returned only in the HTTPS response body. No authentication credential may appear in any URL. The authenticated opaque session expires 30 days after issue. `POST /api/v1/auth/logout` revokes the current session and returns `204 No Content`.

### Phase 1A mock authentication transport

All authentication routes require HTTPS. In M2, `POST /api/v1/auth/steam/login` returns HTTP `201 Created` with the response shape above for a newly created attempt. Its `authorization_url` is an HTTPS URL to the same backend's `GET /api/v1/auth/mock/authorize?attempt_id=<attempt_id>` endpoint and contains only the non-authorizing `attempt_id`; it never contacts Steam or another provider.

**D61 — Mock authorization.** GET `/api/v1/auth/mock/authorize?attempt_id=<attempt_id>` checks anonymous eligibility and returns a non-cacheable HTML page (200). It issues no handoff. POST to the same URL requires the configured HTTPS origin, exactly one attempt reference and an `application/x-www-form-urlencoded` body containing exactly `subject=fixture-user-001` or `subject=fixture-user-002`. Invalid choices or origins return 422 `invalid_request`. Identity overrides in login, exchange or the authorization query are rejected.

POST rechecks eligibility under the write lock, binds the chosen subject and creates one handoff atomically. The 302 callback contains only `attempt_id`. Expired, replayed and D62-invalidated attempts retain the existing 410 response. Exchange validates PKCE and uses the stored binding. In exchange and `/me`, either approved fixture may be returned as `mock_subject`, with `identity_source: "mock"` and `steamid64: null`. Only `/me` supplies the owner UUID.

**Android custom-scheme callback:** `platinumtracker://auth/callback?attempt_id=<attempt_id>` receives only the non-authorizing attempt reference from the backend redirect. It is not the backend mock authorization endpoint.

**Backend session-exchange endpoint:** `POST /api/v1/auth/steam/exchange` returns HTTP `200 OK` with the response shape above only after the verifier is validated and the handoff is atomically consumed. A wrong verifier returns HTTP `400` with `error.code: "invalid_pkce_verifier"` and does not consume the handoff. Unknown, expired, purged, or already-completed attempts, and missing, expired, or already-consumed handoffs, all return the same HTTP `410 Gone` `login_attempt_expired` response above. A completed attempt cannot create another handoff or session.

For allowed hosts, malformed authentication request bodies over HTTPS return HTTP `422` with `error.code: "invalid_request"`. Matching HTTP requests return HTTP `400` with `error.code: "https_required"` before body validation.

`GET /api/v1/me` requires a valid bearer session and returns HTTP `200 OK` with the authenticated identity:

```json
{
  "user_id": "<UUID>",
  "identity_source": "mock",
  "mock_subject": "fixture-user-001",
  "steamid64": null
}
```

`POST /api/v1/auth/logout` requires a valid bearer session, revokes only that session, and returns `204 No Content`. Missing, invalid, expired, and revoked bearer tokens return the existing HTTP `401` `invalid_session` envelope. Session exchange and authenticated requests are HTTPS-only; no HTTP fallback is provided.

**M3 (Decisions 50–52).** Return 204 only on confirmed completion. No residual Steam work exists in the mock implementation, so it never returns 202. Removed credentials receive 401 `invalid_session` even during recovery. For a known inconsistent account (active with an operation or deleting without one), apply the existing generic 500 behavior and require explicit reconciliation. Preserve the four 503 contracts below.

Account deletion first durably transitions the account to a non-active state and revokes all sessions. Any concurrent or subsequent account-scoped request must be rejected; no new sync dispatch or guide-progress operation may be accepted after deactivation. Delete the account/authentication records and all user-specific records required for immediate deletion, including `manual_achievement_state`, `guide_step_progress`, detailed operation history, minimal idempotency records, and server-side pending guide-progress operations before returning successful deletion. If mandatory synchronous deletion fails after deactivation and session revocation, persist a durable pending deletion operation before returning HTTP `503` with the standard error envelope and `error.code: "deletion_incomplete"`. Keep the account disabled, reject account-scoped operations, and retain only the pending operation state needed for recovery; do not restore or retain sessions or token hashes. The backend automatically retries the operation, including after server restarts, and repeated execution must be idempotent. Monitor failed attempts, pending-operation age, and repeated failures. Android treats `503 deletion_incomplete` as incomplete, clears the local session and pending offline operations for that authentication context, and must not present deletion as successful. Once mandatory cleanup completes, remove the pending account-deletion operation, account/authentication records, and all account-identifying authentication data. If residual Steam-derived cleanup remains, track it exclusively through the separate recovery record defined in "Residual Steam-derived cleanup recovery"; retain no authentication tombstone, revoked-session hash, or other account-identifying authentication record. A `202` response with `status: "deletion_pending"` and `deletion_due_by` may be returned only after mandatory cleanup completes and may represent remaining Steam-derived cleanup only. Retry the separate residual Steam-derived cleanup recovery record at startup and hourly, and complete the residual cleanup within 30 days. Unknown, expired, or revoked tokens return HTTP `401` with `error.code: "invalid_session"`; Android ends the local session without inferring deletion and suspends pending operations until validated reauthentication to the same original account (T06). Reject writes through revoked credentials. Never recreate deleted data. Logout revokes only the current application session and preserves the account and its stored data; session expiration does not trigger account deletion. The MVP has no separate account or Steam disconnect operation. Do not use an external queue, infrastructure, or additional dependency for this recovery path.

### Residual Steam-derived cleanup recovery

Residual cleanup of Steam-derived data is tracked independently from the mandatory account-deletion operation.

The mandatory account-deletion operation is responsible for disabling the account, revoking sessions, and completing deletion of all account and authentication records and other user-specific data required for immediate deletion. Once this mandatory cleanup is complete, the account-deletion operation and all remaining account/authentication identifiers must be removed.

If residual Steam-derived cleanup remains, create or retain a separate recovery record dedicated exclusively to completing that cleanup. This record must not retain account identifiers, authentication identifiers, session tokens, token hashes, or other data that identifies or re-establishes the deleted account.

Return `204 No Content` only when mandatory deletion is complete and no residual Steam-derived cleanup remains. Return `202 Accepted` with `status: "deletion_pending"` and `deletion_due_by` only when mandatory deletion is complete and residual Steam-derived cleanup remains.

The separate recovery record must not be treated as an account-deletion operation or as evidence that the account still exists. Its scope is strictly limited to completing residual Steam-derived cleanup. The correlation and cleanup mechanism that allows the backend to locate and remove the residual Steam-derived data without retaining account or authentication identifiers remains an explicit technical decision and must be specified and approved before implementation. Do not invent or implicitly authorize such a mechanism.

The `503` response body is:

```json
{"error":{"code":"deletion_incomplete","message":"Account deletion is incomplete."}}
```

If the initial transaction's commit outcome is uncertain and the backend cannot reconcile persisted state, return HTTP `503 Service Unavailable` with:

```json
{
  "error": {
    "code": "deletion_status_unknown",
    "message": "Account deletion status could not be confirmed. Please try again later."
  }
}
```

Before any new attempt, the backend must reconcile persisted state. An `active` account with no pending operation is normal and means the transaction did not start; a new deletion attempt may be considered. A `deleting` account with its pending operation means the transaction committed; reuse that operation. A `deleting` account without its operation is the Decision 24 inconsistent state; fail closed, do not recreate the operation or run cleanup, and require explicit reconciliation. An absent account with no pending operation means deletion is complete. Return `deletion_status_unknown` only if persisted state cannot be reliably determined. While the outcome remains uncertain, do not start another deletion operation, run cleanup without confirming the durable pending operation exists, or claim deletion started or completed. This response is distinct from `503 deletion_not_started` (confirmed rollback), `503 deletion_incomplete` (the operation durably started but mandatory cleanup failed), and `401 invalid_session` (an authentication/session error, not evidence of deletion status).

If the backend cannot determine whether the final transaction removing the account and pending deletion operation committed, return HTTP `503 Service Unavailable` with:

```json
{
  "error": {
    "code": "deletion_finalization_unknown",
    "message": "Account deletion completion could not be confirmed. Please try again later."
  }
}
```

Reconcile persisted database state before any retry. An absent account and absent pending operation means deletion is complete. A `deleting` account with its pending operation resumes recovery under the durable deletion lifecycle. A `deleting` account without its operation is the Decision 24 inconsistent state: fail closed, preserve its status, never reactivate it or recreate the operation, perform no cleanup/finalization, and require explicit reconciliation. An `active` account without an operation is the normal state, not the Decision 24 inconsistency; a new deletion must follow the initial atomic transaction and it must not be reported as completion of finalization. If persisted state cannot be reliably determined, use this existing `503 deletion_finalization_unknown` contract. Never report success without confirmation, recreate the user, or reactivate the account. After confirmed completion, retain no authentication tombstones or identifying authentication records. This finalization response is distinct from `deletion_not_started`, `deletion_incomplete`, and the initial-transaction `deletion_status_unknown`; do not merge or alter their status codes or messages.

Decision 24 distinguishes the normal `active`-account/no-operation state from the inconsistent `deleting`-account/no-operation state. Decision 25 approves the existing generic server-error behavior for that inconsistent state; no deletion-specific HTTP status or error code is added. The backend must fail closed, preserve the account's status, never reactivate the account or recreate the missing operation, perform no destructive cleanup/finalization, emit a sanitized operational error without account identifiers or sensitive data, and require explicit reconciliation. Android handles the response generically: it must not treat the account as deleted, terminate the current session, automatically retry, or initiate another deletion request. Do not report deletion complete. The four existing deletion error contracts and their statuses, codes, and messages remain unchanged.

Before any account-deletion processing begins, one transaction must atomically disable the account, revoke all active sessions, and create the durable pending deletion operation. If this transaction cannot commit, all three effects roll back, no deletion processing may begin, and no pending operation may be created outside the transaction. Return HTTP `503 Service Unavailable` with:

```json
{
  "error": {
    "code": "deletion_not_started",
    "message": "Account deletion could not be started. Please try again."
  }
}
```

The client may safely retry this response. If the transaction's commit outcome is uncertain, first reconcile against persisted state. Reuse an existing pending operation if the transaction committed; create a new operation only after persisted state confirms the prior attempt did not start. Do not create duplicate concurrent operations. This is distinct from `503 deletion_incomplete`, which applies only after the initial transaction commits and mandatory cleanup then fails. The pending operation created by the initial transaction is the durable retry record; retain and update it after cleanup failure rather than creating another operation.

### Approved mandatory deletion recovery schedule

Apply Equal Jitter from the very first retry. The initial exponential backoff interval is 30 seconds; randomly select the actual retry delay between 50% and 100% of that interval, so the first delay is 15–30 seconds. Double the interval after each failure, cap the interval at one hour, and retry indefinitely until mandatory deletion completes.

Scan pending operations at backend startup and poll for due work every 30 seconds.

Claim each operation with a five-minute worker lease and renew it every minute while work is active. If a worker crashes, its lease expires and a subsequent poll may reclaim the operation. Use atomic claims and fencing so only the current claimant can update or finalize the operation. Cleanup must be idempotent across retries and restarts, must never reactivate the account, and must reject account-scoped operations while deletion is pending. After mandatory deletion succeeds, remove the pending operation and all remaining account/authentication identifiers; retain no authentication tombstones, revoked-session hashes, or other identifying authentication records.

### Approved monitoring and alert delivery

Use structured backend logs, metrics, and worker heartbeat. Do not log tokens, Steam IDs, token hashes, account identifiers, or raw exception data containing sensitive information. The approved Warning/Page conditions are:

| Condition | Trigger | Severity |
|---|---|---|
| Pending deletion age | Older than 15 minutes | Warning |
| Pending deletion age | Older than 1 hour | Page |
| Consecutive cleanup failures for one operation | At least 3 | Warning |
| Consecutive cleanup failures for one operation | At least 5 | Page |
| Worker inactivity | No heartbeat/poll for more than 2 minutes; normal poll interval is 30 seconds | Page |
| Due operation not claimed | More than 60 seconds after becoming eligible for retry | Warning |
| Due operation not claimed | More than 5 minutes after becoming eligible for retry | Page |
| Expired lease not recovered | More than 60 seconds after lease expiry | Warning |
| Repeated lease expiry | Same operation has at least 2 lease expirations within 15 minutes | Page |

Measure due-operation claim delay from `next_attempt_at_ms` or, for expired leases, `lease_expires_at_ms`. Alert conditions and local logs/metrics are approved. External monitoring delivery may be selected later, but no provider or integration is selected or authorized; do not add queues, external services, or dependencies.

The Android MVP requires an authenticated app session before first-launch access to any application functionality, including Library and Tracking; guest mode and guest fallback are not supported. Phase 1 must use mocked authentication only. This app-access requirement does not authorize live Steam/OpenID requests or external account connections. Existing public catalog API route semantics are unchanged by this gate; the Android app must not expose their functionality before authentication.

## Complete accessible Library

### D79–D85 — Phase 2A mock contract

The following refinements apply to D78 synthetic libraries. They preserve the authentication payloads and the M42-08 gate for real integration.

- **D79 — Initial absence.** Before the first attempt, return HTTP 200 with null `data_status`, `items`, `snapshot_id`, `synced_at`, `snapshot_is_stale`, `next_cursor` and `last_refresh`. A successful empty snapshot has `items: []`, an ID and `data_status: "available"`.
- **D80 — Pagination.** Order by ascending `app_id`. Default to 50 entries, with a maximum of 100. Pass the current `snapshot_id` alongside the opaque `cursor` on subsequent requests. A server-generated, high-entropy handle resolves only within that UUID and snapshot. Never derive an offset from client input. The final page has a null `next_cursor`.
- **D81 — Errors.** Use the standard envelope with HTTP 400 `invalid_limit` for invalid sizes or HTTP 400 `invalid_cursor` for invalid handles, including a cursor without a snapshot ID. If the requested ID differs from the caller's current snapshot, return HTTP 409 `snapshot_changed` with `error.current_snapshot_id` from that caller only, before looking up the cursor. Discard the cursor and restart GET with that ID. Do not disclose whether a supplied ID exists elsewhere.
- **D82 — Provenance.** All successful mock Library reads include top-level `data_source: "synthetic"`, even without a snapshot. Fixtures use zero synthetic playtime and null artwork and last-played fields. These entries are not Steam ownership evidence.
- **D83 — Login.** After a successful mock exchange commits, initialize the missing snapshot once per account. Existing snapshots, including empty ones, retain their ID, contents and timestamp. GET never initializes, retries, refreshes or contacts a provider.
- **D84 — Replacement.** Keep only the account's current snapshot. See [ADR-006](ADR-006-persistence-provenance.md#d83d85--synthetic-library-persistence) for write and deletion guarantees.
- **D85 — Failure.** Preserve the committed session. With no successful snapshot after a login trigger, use the D79 null snapshot fields and a non-null `last_refresh` with `outcome: "failed"`, `data_status: "unavailable"` and UTC `checked_at` from that trigger. Emit only a fixed diagnostic. Retry only on the next successful mock login. No scheduled jobs.

### Library response and refresh semantics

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

`support_status` is `supported` or `unsupported` and is separate from ownership, schema availability, player-state availability, and sync outcome. In this MVP, only Portal 2 (620), Stardew Valley (413150), Hades (1145360), and Terraria (105600) are supported for achievement and achievement-guide features. Other accessible owned games remain visible with the exact user-facing label `Not yet supported`. Unsupported games cannot be tracked, synchronized for achievements or offered achievement guides. Expand support gradually by updating the supported-catalog registry.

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

T04 requires one verified milestone per account, game and distinct set of achievement identifiers. Equal counts do not establish set identity. Keep app verification time separate from historical unlock dates, preserve milestones across Tracking changes and delete them on account deletion. See ADR-002.

M42-05 uses a deterministic hash of sorted achievement identifiers. Only a complete, unexpired shared schema and complete Steam evidence permit a new milestone. The initial 24-hour schema lifetime does not expire history.

## Tracking List

Tracking is separate from the Library and requires connectivity for changes. T01 replaces unrestricted membership.

### D87–D91 — Approved synthetic Tracking contract

This amendment governs Phase 2B only. It clarifies T01 eligibility for retained records and supersedes the earlier requirement to check current Library ownership for every Tracking operation. Keep the four pilots, authenticated mock sessions, synthetic provenance and D79–D86 Library contract. Use HTTPS and the existing Bearer, active-account and error-envelope rules. Derive the UUID from the session only. Every operation below is online. No offline mutation queue, Steam calls, sync requests or invented progress.

#### D88 — Resources and representations

All paths below are relative to `/api/v1/me/tracked-games`. Use positive integer App IDs and JSON objects with only the documented fields. Reject duplicate keys, type coercion, nulls and unknown fields. Order positions are zero-based. The following example illustrates a collection, not a seeded membership.

```json
{"data_source":"synthetic","items":[{"app_id":620,"support_status":"supported","added_at":"2026-01-01T00:00:00Z","state":"active","position":0}]}
```

- **GET collection** returns 200 with all memberships in canonical display order, including retained entries outside the Library. Empty means `items: []`. Return no other account's records. No materialization or refresh. Each item has exactly the fields above. Use UTC RFC 3339 for the actual addition time, current catalog support (`supported` or `unsupported`) and `active`, `paused` or `archived`. Support does not prove ownership. Never return achievement counts or completion evidence here.
- **PUT /{app_id}** with no body or `{}` adds an untracked game as active or returns its existing membership unchanged, even if paused. With `{"state":"active"}`, add or explicitly reactivate a paused or archived game. With `{"state":"paused"}`, pause an active game. The only optional extra field is D89's `pause_app_id` for activation. A repeated target state without a swap is a no-op. Return 200 with `{"data_source":"synthetic","item":<canonical item>}` where the placeholder denotes the object above. After a swap refresh the collection before presenting both results.
- **DELETE /{app_id}** without a body removes only the caller's membership in any state. Return 204 without a body even if absent. Preserve Library, achievement states, guide progress, pending operations and verified milestones. Removal ends future dispatch eligibility.
- **PUT /order** accepts `{"app_ids":[620,1145360]}` with the exact current membership set, once each, including retained entries. An empty list is valid only for an empty set. Return 200 with the GET representation. D91 defines the client projection.

T01 permits active or paused to archived only with an account/game historical Steam-verified 100% milestone, irrespective of current percentage. Phase 2B has no such evidence. Reject these `{"state":"archived"}` requests with `completion_required`. Never manufacture archived entries. Reject every other transition outside the matrix above, including untracked to paused or archived and archived to paused. No automatic archival or reactivation.

#### D88 — Concurrency, idempotency and errors

GET and every successful mutation, including 204, return the current strong collection `ETag`, for example `"opaque-version"`. Use one opaque validator per account across all devices, routes and tabs. Bind it to the account, membership revision, represented support and Library snapshot revision. Never expose a raw UUID or accept another account's validator. Missing Library data still permits a validator. Change it on committed changes, including a swap as one change, and never reuse a prior revision after removal and re-addition. A no-op or rollback does not advance it.

All PUT and DELETE requests require exactly one strong quoted `If-Match` from that collection. Authenticate first, validate request syntax, compare against the current version inside the write transaction, then enforce domain rules. A stale precondition fails even for an otherwise idempotent retry. Idempotency concerns effects, not replay of responses. With a fresh matching tag, repeated addition, state assignment, deletion or identical order has no additional effect and preserves timestamps. A swap is conditional, never a command to toggle two states. A repeated swap must not pause another game. After a lost response or 412, GET and reconcile. Never resubmit automatically. Require renewed user intent for any remaining change.

Use the existing `{"error":{"code":"...","message":"..."}}` envelope with a safe message. Do not disclose foreign membership, validators or identifiers. The following rules apply to valid routes under existing HTTPS, authentication and generic server error handling.

| HTTP | Code | Condition |
|---|---|---|
| 401 | `invalid_session` | Existing invalid, revoked, expired or missing session rules |
| 428 | `tracking_version_required` | Mutation without If-Match |
| 400 | `invalid_request` | Invalid ID, body, enum, duplicate order IDs or malformed, weak, multiple or wildcard validator |
| 412 | `tracking_version_conflict` | Well-formed validator does not match the caller's current version |
| 409 | `invalid_order` | Unique ID set differs from current membership |
| 409 | `invalid_transition` | State transition not permitted by T01 |
| 409 | `completion_required` | Archive requested without verified historical evidence |
| 409 | `library_unavailable` | Required ownership evidence cannot be established from a valid current snapshot |
| 409 | `ineligible_game` | Unsupported or absent from a valid Library when adding or reactivating |
| 409 | `active_limit_reached` | Activation would exceed five and no pause choice supplied |
| 409 | `invalid_pause_choice` | Supplied choice fails D89, including a swap without a new activation |

No rejected request changes state. Do not convert an uncertain commit into confirmed failure or success. Refetch the authoritative list before another user decision. These codes do not replace Library pagination errors or establish live sync contracts.

#### D89 — Explicit exchange

At five active games present the current active choices to the player. Never pick automatically. Send a single PUT to the target, for example `{"state":"active","pause_app_id":620}`. Validate the target's transition and D90 eligibility. A supplied pause choice requires a full account, an actual addition or reactivation and a different currently active source belonging to the caller. A retained active entry is a valid source. Reject rather than ignore an inapplicable choice. Recheck all conditions under the same lock as the version check. Commit source pause, target activation, order and revision together. Roll back all effects on failure. Never split the exchange into two requests.

#### D90 — Eligibility and retention

Check current game ownership and support **only on actual addition or reactivation**. Require a complete, current, available synthetic snapshot for this UUID and a supported catalog entry present in it. Missing, stale, private, unavailable or failed evidence cannot authorize activation. A valid empty snapshot proves absence. A cached page or client claim is insufficient.

Reads, pausing, removal and ordering require account authorization but no Library availability or current game entitlement. Preserve membership, state, order and addition time on support or ownership loss, snapshot replacement or recovery. Active entries still occupy slots. Never silently pause, prune, reactivate or grant achievement or guide access. Refresh a stale validator before a new user decision even when no eligibility check is needed.

#### D91 — Display order and Library filter

Maintain one contiguous order across all states. Append additions and re-additions with a new addition time. Pause, resume and exchanges preserve positions and timestamps of existing members. Compact on removal. Reorder a tab by permuting only its existing slots and submitting the whole list. For example, swapping the active entries of [active A, paused B, active C] yields [C, B, A]. The server validates the complete permutation against the caller's membership, not the Library.

Tracked is the intersection of the displayed account's full Library and all tracked IDs, irrespective of state or current support. Apply search and alphabetical Library order independently of Tracking order. Missing Library entries stay manageable in Tracking only. Unsupported entries keep their label. Distinguish unavailable membership from a confirmed empty list. Never mix accounts or partial pages. T07 Home priority is independent of display order.

#### Full integration boundary

Outside synthetic 2B, preserve the existing authenticated collection, idempotent addition, non-destructive removal and order routes. T01 permits reactivation only with a free slot or an atomic manual exchange. A supported addition is persisted before the client requests `tracking_added` through `/sync`. Reactivation also requires a targeted refresh, with live encoding still pending. ADR-004 governs in-flight results. Membership changes never issue provider requests themselves. No live behavior is authorized here.

**M42-06.** Persist explicit reactivation before requesting sync. Enforce five active slots transactionally across devices. The user manually chooses which game to pause when capacity is full. Do not infer new request fields, triggers or error codes.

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

`trigger` is `app_open`, `tracking_added`, or `manual`; there is no `background` trigger. `app_id` must be `null` for `app_open` and exactly one App ID for the two targeted triggers. `tracking_added` is sent only after the game is added to the Tracking List and only for a supported game. Targeted requests require the game to be owned, tracked, and supported; invalid requests are rejected before creating a run (`404 game_not_owned`, `409 game_not_tracked`, or `409 game_not_supported`). Manual refresh is valid in all tracked states without affecting capacity or state. Reactivation requests an update under the same cooldown as addition. Its encoding remains open. A manual cooldown bypass is allowed once per user per 15-minute window; the restarted 15-minute window retains the consumed bypass. App-open, addition and reactivation cannot bypass. A cooldown-rejected tracking addition remains persisted and qualifies for the next eligible app-open run only if still active.

An app-open run refreshes and persists the accessible Library first, then achievement state for active supported games only. If the Library refresh is private, unavailable, or fails, preserve the last successful snapshot and use it to verify ownership; do not dispatch calls for games whose ownership cannot be verified from a successful snapshot. If no successful snapshot establishes ownership, report the planned game item as `not_processed` with `ownership_unverified`. A successful new snapshot that does not contain a tracked game makes that game ineligible for achievement dispatch. Report its planned achievement item as `not_processed` with `game_not_owned`; do not dispatch any provider call for that game. The response includes the latest successful `library_snapshot_id` (or `null` if none exists). The Android client then calls `GET /api/v1/library`, which returns that persisted snapshot and makes no Steam calls. Targeted requests do not refresh the Library; their response includes the current snapshot ID for reference.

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

Dispatch sequentially under ADR-004. At the global daily limit of 90,000 calls enter degraded mode without an automatic Steam queue. Specify the response mapping separately. Do not conflate this with per-user cooldown.

`GET /api/v1/sync/status/{run_id}` returns the current/final run for its owner and an active account. Check account status before replaying idempotency results. Before every new achievement request, including retries, recheck trigger eligibility under ADR-004. In-flight calls may finish and persist observations after pause, archive or removal. Continue other games and never recreate or reactivate membership. Once account deletion begins, do not start further provider calls or persist or process any results from in-flight calls. Unstarted work after untracking or account deletion is `not_processed`. If a call is stopped by timeout, use item outcome `timed_out`. Account deletion takes precedence over all synchronization work, as defined in ADR-004. Global final status is derived only from item successes/failures as defined above; cancellation is not a separate global status.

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

First authentication requires connectivity. Allow offline access until the local 30-day session expires, then require reauthentication. The backend remains authoritative. Devices cannot immediately detect remote revocation offline.

Persist step changes locally and reflect them immediately in the UI. Retain the account-specific queue across shutdown and transient failures. Deliver automatically only in the foreground on reconnection or online reopen with a validated session. Never initiate Steam sync. Preserve server authority, version isolation, operation identity, replay, conflict resolution and retention.

An invalid session suspends delivery. A `401 invalid_session` ends the local session without proving deletion. Keep pending operations isolated until the same original account reauthenticates. Never deliver through a different identity. Confirmed account deletion clears local account data and pending operations. Preserve the existing `503 deletion_incomplete` rule to clear session and pending operations without claiming success. Other deletion responses retain their distinct handling.

This supersedes discarding queued operations on a bare `401`. Other offline devices cannot be remotely erased. Keep pending guide operations until acknowledged unless deletion cleanup applies. Reject old tokens and never infer deletion from them. No tombstone is retained. Use Keystore-backed protection, isolate data by internal UUID and exclude sensitive data from backups. Atomically persist step progress and its outbox operation. Deliver only in the foreground with a validated session for that UUID. Retry transient delivery failures with exponential backoff and jitter, first retry after 5–10 seconds, maximum delay five minutes. Preserve idempotency and reconcile with authoritative server progress. Warn about pending changes at logout. Revoke only the current session when possible, clear the local token and reconstructible personal cache, and keep preferences and protected pending operations. Offline logout does not confirm remote revocation. Never replay pending changes under a different UUID, even after recreation with the same SteamID. Queue storage, retry scheduling details and local protection mechanisms remain open.

Progress is strictly scoped to `(guide_id, guide_version, step_id)`. A new guide version starts with uncompleted progress; old-version progress remains associated only with that version and can be retrieved only with that version's guide content. Do not copy progress to a revised version automatically. Any future explicit step mapping/carry-forward is a separate editorial/product decision.

On account deletion, disable the account and revoke all sessions first, then delete account/authentication records and all user-specific records required for immediate deletion, including `manual_achievement_state`, canonical `guide_step_progress`, detailed history, all minimal idempotency records, and server-side pending guide-progress operations without retention or anonymization. If mandatory deletion fails, return `503 deletion_incomplete`, keep the account disabled, and use server-owned recovery/retry without reactivation; do not report success until cleanup completes. These deletions complete before returning successful `204` or `202`. Do not retain an authentication tombstone or revoked-session hash after successful deletion. A `202 deletion_pending` response may cover remaining Steam-derived cleanup only. The deleted account remains unusable; after account/session records are removed, an old token is treated as unknown and receives `401 invalid_session`, not a deleted-account-specific response.

Minimal idempotency records necessarily accumulate with accepted operations while an account remains active. Keep one compact record per unique operation ID, store only the identity and original result fields specified above, and do not impose an arbitrary expiry or discard records to control growth. Before deployment, estimate storage using measured operation rates and row sizes; monitor per-account and aggregate record counts/storage, alert against capacity-based operational thresholds, and select any request-rate controls based on measured capacity. Pre-acceptance throttling must not acknowledge or discard a queued offline operation; the client retains it until a definitive server acknowledgement.

## Decision history and acceptance

This revision replaces the prior `/api/v1/me/settings/background-sync` consent endpoints and the `background` sync trigger. There is no periodic/automatic background Steam sync. ADR-004 records the superseded behavior and the new trigger/budget policy. This revision also defines snapshot retrieval, final run/item outcomes, cross-device progress reads, and account-deletion behavior. The approved retention policy separates 90-day detailed operation history from account-lifetime minimal idempotency records, allowing exact replay after history expiry. Offline guide-progress delivery is independent from Steam synchronization and never initiates provider calls.

Contract tests must cover: mock authentication identity/null `steamid64`; reference-only or bare callback URLs with no authentication credential; exchange of `attempt_id` plus verifier over verified HTTPS; atomic single-use handoff consumption; 10-minute server-enforced login-attempt expiry, 24-hour post-expiry retention/purge, and fresh-attempt recovery; Decision 29's identical `410 Gone`/`login_attempt_expired` response for retained-expired, unknown, and purged attempts, no existence disclosure, no use of `401 invalid_session`, and Android starting a new attempt without clearing an existing session; separate authentication tables, SHA-256 state hash and PKCE challenge storage without the verifier, migration order, cleanup, and SQLite concurrency for workers sharing one local database file; HTTPS-only session exchange; complete Library versus Tracking List; `Not yet supported` display and rejection of Tracking for unsupported owned games; no provider dispatch or achievement-guide access for unsupported games; app-open, addition/reactivation, and per-game trigger scope; snapshot persistence/retrieval without duplicate provider calls; cooldown and manual bypass; budget, retries, lock/idempotency and global/item outcomes; untracking during a run; independent `steam_achievement_state`, `manual_achievement_state`, and `guide_step_progress`; progress reads on a new device; operation identity/replay, exact replay after detailed history expiry, conflicting ID reuse, server timestamp/sequence ordering, version isolation, 90-day history deletion without idempotency loss; and account deletion's atomic initial transaction, exact `503 deletion_not_started` response and rollback/no-cleanup behavior, `503 deletion_status_unknown` only when initial persisted state cannot be reliably determined, `503 deletion_incomplete` only after a durable pending operation is recorded, exact `503 deletion_finalization_unknown` response when final persisted state cannot be reliably determined, the five Decision 24 account/operation state combinations, correct initial-versus-final reconciliation, fail-closed handling without operation recreation or cleanup for `deleting`/no-operation, sanitized operational logging, existing generic server-error handling under Decision 25 with no new deletion-specific HTTP status or error code, Android handling without deletion inference/session termination/automatic retry/new deletion request, absent-account-and-operation completion recognition, operation-resume behavior, no reactivation, approved Equal Jitter from the first retry, lease/fencing and idempotent restart recovery, each approved monitoring threshold and sensitive-data exclusion, removal of the pending operation after mandatory cleanup, no tombstones after success, and rejection of delayed offline operations submitted with revoked credentials. The four existing deletion error contracts and their status codes, codes, and messages remain unchanged; Decision 25 creates no fifth deletion-specific contract. Phase 1 remains fixture-only and does not authorize live provider requests. Separation of mandatory account deletion from residual Steam-derived cleanup; creation and use of a separate recovery record without account or authentication identifiers; removal of the account-deletion operation after mandatory cleanup; `204` only when no residual Steam-derived cleanup remains; `202 deletion_pending` only when residual Steam-derived cleanup remains; and verification that the residual cleanup correlation mechanism is explicitly approved before implementation.

M4.1.2 acceptance also covers concurrent attempts at the fifth slot, archive eligibility based on verified history even when current progress falls below 100%, rejection without a milestone, non-destructive removal and re-addition, every trigger/state combination, changed sets with equal size, and offline replay isolation after session loss.

## M2 request precedence and replay protection

**Decision 31.** A new valid login returns 201. Enforce uniqueness on the SHA-256 state hash. A duplicate active, completed or expired-but-retained attempt returns HTTP 422 with `{"error":{"code":"invalid_request","message":"The request is invalid."}}`. Do not reveal the original attempt, extend it, overwrite it or create other authentication records. Concurrent valid submissions of the same new state yield one 201 and one 422. After purge, validate normally. Handle only the state-hash conflict this way. Preserve unrelated storage failures.

**Decisions 39–40.** The M2 guarded routes are POST `/api/v1/auth/steam/login`, GET `/api/v1/auth/mock/authorize`, POST `/api/v1/auth/steam/exchange`, GET `/api/v1/me` and POST `/api/v1/auth/logout`. D61 also guards POST on the mock authorization path. M3 applies the same guards to DELETE `/api/v1/account`. Reject disallowed hosts first with the native 400 `Invalid host header`. For matching routes and methods on an allowed host, HTTP always returns 400 `https_required` before content validation, credentials, service calls, opportunistic cleanup or database access. HTTPS retains the existing validation and session errors.

**Decision 41.** Malformed verifiers return 422 `invalid_request`. For well-formed requests, expired or replayed handoffs return 410 `login_attempt_expired` before PKCE comparison. A wrong verifier returns 400 `invalid_pkce_verifier` without creating a user or session, consuming the handoff or extending validity. A correct retry can succeed while both records remain valid.
