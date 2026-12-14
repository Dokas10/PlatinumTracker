# ADR-005: Separate catalog and user data API boundaries

**Status:** Accepted

Guide and game catalog reads are distinct from authenticated library and progress routes. Every user-specific read/write checks ownership. Use versioned typed responses, pagination where needed, stable error codes, and distinguish unavailable data from empty data. A disconnected account is unauthorized immediately and cannot start or continue sync work.

## MVP JSON contracts

All examples use JSON over HTTPS. Bearer session tokens are sent only in the `Authorization` header. Error responses use `{"error":{"code":"...","message":"..."}}`; cooldown errors may include `retry_at`.

### Authentication

`POST /api/v1/auth/steam/login`

```json
{"state":"<random-state>","code_challenge":"<base64url-SHA256-verifier>","redirect_uri":"platinumtracker://auth/callback"}
```

```json
{"authorization_url":"https://steamcommunity.com/openid/...","expires_at":"<UTC timestamp>"}
```

The OpenID callback is a browser redirect, not JSON. On success it redirects to `platinumtracker://auth/callback?code=<single-use-code>&state=<state>`. The app verifies state, then calls `POST /api/v1/auth/steam/exchange`:

```json
{"code":"<single-use-code>","code_verifier":"<original-random-verifier>"}
```

```json
{"access_token":"<opaque-token>","token_type":"Bearer","expires_at":"<UTC timestamp>","steamid64":"<decimal-string>"}
```

The code expires in 2 minutes and can be exchanged once. The session expires 30 days after issue. `POST /api/v1/auth/logout` revokes the current session and returns `204 No Content`.

`DELETE /api/v1/account` disables the account and revokes all sessions before canceling sync. It then deletes user-specific Steam data synchronously; return `204 No Content` after deletion commits. If deletion cannot finish during the request, return `202` with `status: "deletion_pending"` and `deletion_due_by`; keep the account disabled and retry cleanup at service startup and hourly (no external queue). All user-specific Steam data must be gone within 30 days. No session remains usable after the request begins.

```json
{"status":"deletion_pending","requested_at":"<UTC timestamp>","deletion_due_by":"<UTC timestamp, at most 30 days later>"}
```

`GET /api/v1/me/settings/background-sync` reads the saved consent state:

```json
{"background_sync_enabled":false,"updated_at":null}
```

`PUT /api/v1/me/settings/background-sync` controls periodic background sync:

```json
{"enabled":true}
```

```json
{"background_sync_enabled":true,"updated_at":"<UTC timestamp>"}
```

The default is `false`. The app schedules WorkManager only after a successful `PUT` response with `enabled: true`. On revocation, cancel the local schedule immediately, then persist `false`; the backend cancels in-flight background sync and rejects `trigger: "background"` requests. App-open and manual sync remain available.

### Library

`GET /api/v1/library?cursor=<optional>&limit=<optional>` (authenticated):

```json
{"data_status":"available","items":[{"app_id":620,"name":"Portal 2","playtime_minutes":120,"last_played_at":null,"artwork_url":null}],"next_cursor":null,"synced_at":"<UTC timestamp>"}
```

`data_status` is `available`, `private`, or `unavailable`. `items: []` means an available, empty result; for `private` or `unavailable`, `items` is `null`. Transport/API failures use the error envelope.

### Public game catalog

`GET /api/v1/games` lists the fixed pilot catalog in order: Portal 2 (620), Stardew Valley (413150), Hades (1145360), and Terraria (105600). The initial implementation is fixture-backed and does not imply that Steam returned or verified these titles or that a user owns them. Pagination is unnecessary for this bounded set.

```json
{"data_source":"fixture","items":[{"app_id":620,"name":"Portal 2","artwork_url":null,"metadata_updated_at":null}]}
```

`GET /api/v1/games/{app_id}` returns the same game fields under `game`, with `data_source: "fixture"`. Unknown IDs return `404` with `{"error":{"code":"game_not_found","message":"Game not found."}}`. Artwork and metadata timestamps remain `null` until permitted, verified catalog data is available. Catalog reads are public and separate from user-specific library data.

### Achievement reads

`GET /api/v1/games/{app_id}/achievements/catalog` is a public, definition-only catalog. It returns synthetic pilot fixtures only, marked by `data_source: "fixture"` and `schema_status: "fixture"`, and never includes user unlock or manual progress. Items are ordered by ascending `display_order` and contain `api_name`, `display_name`, `description`, nullable `icon_url`, `hidden`, and `display_order`. A supported game with no definitions returns an empty `achievements` array; an unknown/non-pilot App ID returns `404 game_not_found`.

This catalog endpoint is distinct from the existing authenticated `GET /api/v1/games/{app_id}/achievements` contract below, which continues to return Steam-observed and manual progress states.

`GET /api/v1/games/{app_id}/achievements` (authenticated) returns independent Steam and manual state:

```json
{"schema_status":"available","player_state_status":"available","achievements":[{"api_name":"ACHIEVEMENT_API_NAME","name":"Example","description":"Example description","icon_url":null,"steam_state":{"status":"unlocked","unlock_time":null,"observed_at":"<UTC timestamp>"},"manual_state":{"status":"completed","note":null,"updated_at":"<UTC timestamp>"}}],"steam_completion":{"unlocked":1,"total":1,"percent":100.0}}
```

Steam state is `unlocked`, `not_unlocked`, or `unknown`. Use `not_unlocked` only when a successful, complete Steam response establishes that state; otherwise use `unknown`. `schema_status` is `available` or `unavailable`; `player_state_status` is `available`, `partial`, or `unavailable`. When the schema is unavailable, or player state is not complete, `steam_completion` is `null`; do not count unknown achievements as locked or manufacture a percentage. Manual state is `completed`, `incomplete`, or `null` and never changes Steam state.

### Sync

`POST /api/v1/sync` (authenticated; requires an `Idempotency-Key` UUID header): `{"trigger":"app_open","app_id":null,"bypass_cooldown":false}`. `trigger` is `app_open`, `manual`, or `background`; `app_id` may be set only for a user-requested single-game sync and must identify an owned game in the accessible library. Omit `app_id` to refresh the library first, then owned pilot games in order 620, 413150, 1145360, 105600. Do not send a list or fan out beyond the four pilot games. An explicit game request refreshes only that game. A manual Sync Now request may set `bypass_cooldown` to `true`; it is allowed once per 15-minute window.

```json
{"run_id":"<id>","status":"partial","started_at":"<UTC timestamp>","finished_at":"<UTC timestamp>","next_sync_at":"<UTC timestamp>","library_status":"updated","games":[{"app_id":620,"status":"updated","updated_count":4,"error_code":null},{"app_id":413150,"status":"failed","updated_count":0,"error_code":"steam_unavailable"}]}
```

Overall `status` is `complete`, `partial`, `timed_out`, or `cancelled`; use `timed_out` when the 30-second overall budget expires and include completed results plus `timed_out`/`not_processed` outcomes. Use `partial` when the run finishes within budget but one or more games fail or are unavailable. `library_status` is `updated`, `unchanged`, `private`, `unavailable`, `failed`, `timed_out`, or `not_requested` (for a single-game sync). Per-game status is `updated`, `unchanged`, `not_owned` (pilot title absent from an accessible library), `not_in_library` (explicit request), `unavailable`, `failed`, `timed_out`, `cancelled`, or `not_processed`. A 5-second Steam-call timeout is a per-game `timed_out` result; the run may continue for other games. A cooldown rejection is HTTP `429` with `error.code: "sync_cooldown"` and `retry_at`. A background request without consent is HTTP `403` with `error.code: "background_sync_not_consented"`.

Check account status and (for `trigger: "background"`) current consent before lock lookup or idempotency replay. The database-backed per-user lock allows one active run. A repeated key and identical payload returns the same active run/result; the same key with a different payload is `409 idempotency_conflict`. A concurrent request with identical payload but a different key returns `202` with the active `run_id` and status URL. A concurrent request with a different payload returns `409 sync_in_progress` with the active `run_id`. Neither starts another run. `GET /api/v1/sync/status/{run_id}` returns that run's current/final result, subject to account ownership and active-account checks.

### Manual achievement progress

`PUT /api/v1/me/games/{app_id}/achievements/{api_name}/manual` (authenticated):

```json
{"status":"completed","note":"<optional user note>"}
```

```json
{"app_id":620,"api_name":"ACHIEVEMENT_API_NAME","manual_status":"completed","note":null,"updated_at":"<UTC timestamp>"}
```

`status` is `completed` or `incomplete`. `DELETE` on the same route clears the manual entry and returns `204 No Content`. These operations never change Steam-observed state.

**Consequence:** Keep MVP sync handling in the API process; do not add a queue service. Return partial results within the request budget. Contract fields are implementation defaults and must remain consistent with ADR-003/004.

**Acceptance:** Contract tests must verify consent default/revocation, immediate account disable/session revocation/sync cancellation and bounded deletion, independent Steam/manual achievement fields, exact pilot and single-owned-game scope, and duplicate/idempotent request behavior including explicit partial/timeout outcomes. Phase 1 uses fixtures; contracts do not authorize live provider requests.
