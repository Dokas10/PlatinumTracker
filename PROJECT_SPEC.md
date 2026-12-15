# Platinum Tracker — Initial Product & Technical Specification

**Version:** 0.2 | **Status:** Active development | **Product direction consolidated:** 2026-12-14

## 1. Product vision
Platinum Tracker helps Steam players complete games to 100% by combining their Steam library and achievement progress with structured, curated achievement guides.

It should answer: which games are owned; which achievements remain; how to unlock each achievement; whether it is missable or requires a particular playthrough; and which next steps help avoid replaying a game.

The product direction in §14 records additional product-owner requirements and ideas. It does not silently change the approved MVP or accepted architecture. Existing project invariants and accepted ADRs remain authoritative where a conflict is identified.

## 2. Confirmed product decisions

| Topic | Decision |
|---|---|
| Platform | Android |
| Android | Kotlin + Jetpack Compose |
| Guide model | Curated, structured, step-by-step |
| Sources | Mixed: Steam Community guides, game wikis, IGN and other credible sources |
| Guide language | English for MVP |
| Steam sync | Synchronization can be triggered by app opening, adding a game to Tracking, or explicitly requesting a per-game refresh. |
| Sync behavior | Synchronous backend request; 30-second overall budget, 5-second per-call timeout, at most one transient retry, 15-minute per-user cooldown and one manual per-game bypass per window |
| Sync scope | Full accessible Library is separate from the Tracking List; achievement sync is limited to tracked supported pilot games |
| App session | Single-use 2-minute handoff; opaque session expires after 30 days; Android token stored in Keystore-backed encrypted storage |
| Development | Supervised; human approval before implementation milestones and merges |
| Budget | Zero-cost tools/services where feasible |
| Backend | Python + FastAPI |
| Local persistence | Room on Android; SQLite for local backend development |
| Future database | PostgreSQL-compatible design |
| Local development | Android/backend run locally; backend SQLite; Steam responses mocked by default; local secrets file ignored by version control |

This table describes the current project baseline. New requirements and ideas captured in §14 are separately classified as owner-stated direction, proposed future scope, or unresolved; recording them here does not approve an MVP or architecture change.

## 3. MVP scope

### Steam account and library
- Associate a Steam account using Steam OpenID.
- Obtain SteamID64; never ask for or store the Steam password.
- Import owned games where Steam privacy settings and API access permit.
- Show game name, app ID, playtime when available, and permitted artwork.
- Explain when private profile/game details prevent retrieval.
- Keep Steam Web API credentials on the backend only.
- The MVP has no separate account or Steam disconnect operation. Logout revokes only the current application session and preserves the account and all stored data. Account deletion immediately disables the account, revokes all sessions, cancels further processing, and deletes `manual_achievement_state`, `guide_step_progress`, detailed guide-progress operation history, guide-progress idempotency records, and server-side pending guide-progress operations before responding. Remaining Steam-derived data may use pending cleanup for no more than 30 days.

**Initial limitation:** support publicly accessible Steam profile/game details first. Do not promise access to private libraries.

**Supported game scope:** the complete accessible Steam Library may contain games beyond the pilot. Full achievement and achievement-guide support is initially limited to four pilot titles. Their Steam store pages list Steam achievements; this does not guarantee that the Web API will return a usable schema or player state. Validate each through permitted API checks before live integration. Record inaccessible cases rather than silently substituting assumptions. Other owned games remain visible with the label **Not yet supported** and are never sent for achievement synchronization or offered achievement guides. Any owned Library game may be added to Tracking, including unsupported games. Supported-catalog expansion is gradual.

| Candidate | Steam App ID | Pilot purpose |
|---|---:|---|
| Portal 2 | 620 | Narrative puzzle and co-op; [Steam page](https://store.steampowered.com/app/620/) |
| Stardew Valley | 413150 | Long-running, multi-system progression; [Steam page](https://store.steampowered.com/app/413150/) |
| Hades | 1145360 | Roguelite progression and repeated-run guidance; [Steam page](https://store.steampowered.com/app/1145360/) |
| Terraria | 105600 | Sandbox progression and broad achievement set; [Steam page](https://store.steampowered.com/app/105600/) |

The pilot validates integration and curation effort; it does not promise a complete guide for every achievement. Set guide coverage targets only after measuring review effort and rights clearance. See the [Phase 0 validation checklist](docs/phase0-validation-checklist.md); all endpoint and source-rights checks remain pending.

**MVP sync scope:** on app open, refresh and persist the complete accessible Library and then synchronize achievements only for tracked supported games. Adding a supported game to Tracking requests sync for that game; adding an unsupported game does not make a Steam request. Pull-to-refresh synchronizes only the selected tracked supported game. Other triggers do not make Steam requests. The 30-second budget includes Library refresh; global run outcomes and individual item outcomes are defined separately in ADR-004/005.

### Achievement tracker
- Retrieve each supported game's achievement schema.
- Retrieve player achievement state when Steam makes it available.
- Show name, description, icon where available, unlocked state, and unlock time where available.
- Show unlocked count, total count, and completion percentage.
- Return `steam_achievement_state` and `manual_achievement_state` separately; neither overwrites or masks the other, and neither is `guide_step_progress`. Calculate Steam completion only with a valid schema and complete player state; otherwise return unknown completion without a percentage.
- Allow users to create or clear `manual_achievement_state` annotations when Steam data is unavailable. These annotations do not modify `steam_achievement_state` or `guide_step_progress`; Steam synchronization never overwrites either.
- Handle games without Steam achievements or unavailable schemas.
- Unknown, unavailable, and failed states are not equivalent to locked.

### Curated achievement guides
Each guide is associated with Steam App ID and achievement API name and may contain:
- Unlock-condition summary and ordered steps.
- Prerequisites.
- Missable status: `yes`, `no`, or `unknown`.
- Playthrough requirements, difficulty notes, chapter/quest/location/collectible details.
- Spoiler level.
- Source records: name, canonical URL, source type, attribution, access/verification dates, and usage/permission notes.
- Editorial status: `draft`, `needs_review`, `verified`, or `deprecated`.

Guides are in English for the MVP.

**Content policy:** do not copy substantial third-party walkthroughs, articles, or wiki pages without permission. Respect terms, copyright, robots/access restrictions, and API conditions. Prefer official APIs, permitted feeds, user-submitted material with appropriate rights, and original summaries/instructions. If reuse is not permitted, retain source metadata and a link; write independent guidance only when supported by evidence. Never bypass paywalls, access controls, or anti-bot mechanisms.

Guide publication requires factual review and a separate rights decision. Link each factual claim to its supporting evidence. Record the rights basis/license or permission evidence, required attribution, reviewer, and review dates. Default to links and original writing; source discovery does not grant reuse permission. Keep unknown or conflicting claims explicit.

Keep Steam achievement metadata, Platinum Tracker guide content, and external source references distinct.

### Library and dashboard
- List imported games and show achievement completion and remaining count.
- Filter by all, in progress, completed, and not started where data supports it.
- Show game details, achievements, and guide availability.

### Steam synchronization
- Synchronization can be triggered by app opening, adding a game to Tracking, or explicitly requesting a per-game refresh.
- An app-open sync refreshes and persists the complete accessible Library, then synchronizes achievements only for tracked games in the four-game supported pilot. Track-add and manual refresh request only that supported game. Adding an unsupported game to Tracking makes no Steam request.
- `POST /api/v1/sync` runs synchronously within a 30-second overall budget, with a 5-second timeout per Steam call and at most one transient retry. Identical in-flight requests may return `202`.
- Supported sync triggers observe the 15-minute per-user cooldown; one explicit per-game manual refresh may bypass it once per window. A cooldown-rejected supported track addition remains in Tracking and is eligible on the next app-open sweep or explicit refresh.
- Return global run status separately from planned-item outcomes: transient `running`, then final `completed` (all planned items succeeded), `partially_completed` (some succeeded and some failed, timed out, or were not processed), or `failed` (none succeeded). Library and eligible-game items independently report `success`, `failed`, `timed_out`, or `not_processed`; detailed Library privacy/unavailability remains in its `data_status` and error code.
- App-open always plans a Library refresh, even with no supported tracked games; a valid targeted sync plans exactly one supported tracked game. Reject invalid/no-op targeted requests before creating a run; never return a success-shaped empty run.
- For large Tracking Lists, start with never/least-recently-attempted supported games, use Tracking List order as a tie-breaker, and stop dispatching at the 30-second budget. Report remaining games as `not_processed`; a later app open or explicit refresh is the only retry mechanism.
- If a game is removed from Tracking during a run, do not start further Steam calls for it. A provider call already issued may finish and its observation may be stored; remaining work is `not_processed`. Account deletion prevents all remaining Steam calls.
- Use the per-user database lock to coalesce/prevent concurrent work. Clients send an `Idempotency-Key`; duplicate and conflicting requests follow ADR-004/005.
- Make sync idempotent and safe to retry.
- Cache and rate-limit Steam API calls on the backend.
- The sync response returns the latest successful Library snapshot ID; Android fetches and verifies that snapshot through `GET /api/v1/library`, which never calls Steam.
- Show last successful sync and errors.
- Avoid excessive polling; do not promise real-time updates.
- Keep `steam_achievement_state`, `manual_achievement_state`, and `guide_step_progress` independent; Steam synchronization never overwrites `manual_achievement_state` or `guide_step_progress`.

## 4. Out of scope for MVP
- PlayStation, Xbox, Epic, GOG, Nintendo, or other platform integrations.
- Automatic game-state detection while playing.
- Desktop companion, social feed, leaderboards, chat, subscriptions, ads.
- AI-generated guides shown without human/source validation.
- Guaranteeing every Steam game has a complete guide.
- Scraping sources that prohibit automated access or reuse.
- Favourites/pinning and dashboard polish beyond core library, progress, and guide-availability views.

## 5. Primary user journeys

### Connect Steam
1. User chooses Connect Steam.
2. Android opens backend-controlled Steam OpenID flow in browser/custom tab.
3. Steam authenticates the user.
4. Backend validates OpenID and obtains SteamID64.
5. App exchanges a single-use handoff for a 30-day opaque session, not a Steam API key. The token is stored in Android Keystore-backed encrypted storage and never placed in a URL.
6. App requests the accessible library.

### Review a game
1. User selects a game.
2. App loads achievement schema and player state.
3. App displays completion summary.
4. User selects an achievement.
5. App displays guide, source references, spoiler warning, and verification date.

### Steam synchronization
1. App opens and requests an app-open sync when connected.
2. The backend refreshes and persists the accessible Library snapshot, then synchronizes tracked supported pilot games within the budget.
3. The response includes the latest successful Library snapshot ID. The app fetches that persisted snapshot with `GET /api/v1/library`, verifies the ID, updates Room, and displays its timestamp/stale state. The GET does not trigger a Steam request.
4. Adding a game to Tracking requests that game's sync; pull-to-refresh requests only the selected game.
5. No periodic or scheduled background Steam sync is performed. A failed/not-processed item is retried only on a later app open or explicit refresh.

### Guide unavailable
Show an explicit “Guide not available yet” state and permitted external links where available. Never invent instructions.

## 6. Proposed architecture

### Components
- Android: Kotlin, Jetpack Compose, ViewModel/StateFlow, Coroutines/Flow, an approved HTTP client, Room, and the Preferences DataStore dependency approved by ADR-008. WorkManager is not used for Steam synchronization.
- Backend: Python, FastAPI, Pydantic.
- Backend persistence: SQLite locally; PostgreSQL-compatible schema for future hosting.
- Use explicit, versioned migrations and UTC timestamps; no hosted database is provisioned for the MVP.
- Steam: backend-only Web API adapter and OpenID relying-party flow.
- Guide workflow: manual curation by default; source-specific adapters only where access and reuse rules are documented. No unrestricted generic scraper.
- Editorial status (draft, needs_review, verified, deprecated) is separate from rights clearance.
- Start as one Android application and one backend deployment. Organize by feature/domain/data boundaries; add modules or infrastructure only when an identified need and human approval justify them.
- Pending account-deletion cleanup and expired guide-operation-history purges run at startup and hourly in the backend process; no external queue or scheduler is required.
- Tests: Android unit/UI tests where practical; backend pytest and API contract tests.

### Android module proposal
Keep the MVP in `:app`, with package-level UI, domain, and data boundaries. Split Gradle modules only when code ownership, build performance, or dependency isolation demonstrates a need.

The Android Dark Neon design system uses Material 3, remains within `:app`, and preserves MVVM with manual dependency wiring. Its accepted token structure, Preferences DataStore theme preference, foundational component APIs, accessibility targets, previews, and implementation sequence are defined in [ADR-008](docs/decisions/ADR-008-android-design-system.md). Palette values remain provisional pending contrast review; gradients and glow are deferred.

### Backend package proposal
- `api/` — versioned routes.
- `auth/` — Steam OpenID and app sessions.
- `integrations/steam/` — Steam client, DTOs, mapping, rate limiting.
- `games/`, `achievements/`, `guides/`, `sources/`, `sync/`.
- `persistence/` — models and repositories.
- `tests/` — unit, integration, contract tests.

## 7. Initial data model

Conceptual only; review before implementation.

**User:** internal UUID, unique SteamID64, created_at, last_login_at, deletion_requested_at where applicable.

**LibrarySnapshot:** user_id, snapshot_id, data_status, synced_at, and persisted Library entries. Each successful app-open refresh creates a new snapshot ID; failures preserve the last successful snapshot.

**TrackedGame:** user_id, app_id, tracking_order, added_at, support_status. Any owned Library game may be tracked; unsupported games display `Not yet supported` and are never achievement-synced or offered achievement guides.

**AppSession:** user_id, server-side token hash, created_at, expires_at (30 days), revoked_at. No refresh flow in the MVP.

**Game:** Steam App ID, name, optional artwork URL, metadata_updated_at.

**UserGame:** user_id, app_id, playtime_minutes, last_played_at, last_library_refresh_at.

**AchievementDefinition:** app_id, achievement API name, display name, description, icon URLs, schema_updated_at. Unique `(app_id, api_name)`.

**UserAchievement:** user_id, app_id, achievement API name, nullable `steam_achievement_state` (unlocked state, unlock time, and observation time), nullable `manual_achievement_state` (user annotation, notes, and update time). Persist these independently from each other and from `guide_step_progress`; no Steam response is not a locked result.

**AchievementGuide:** id, app_id, achievement API name, language (`en` for MVP), summary, ordered steps/claims, missable status, difficulty/playthrough notes, spoiler level, editorial status, reviewer, verification date, version, created_at, updated_at.

**GuideSource:** id, source name/type, canonical URL, author/publisher, access date, attribution, rights basis/license or permission evidence, permitted uses, rights review date. Link sources to claims they support; keep factual verification and rights clearance separate.

**SyncRun:** id, user_id, idempotency_key, request_fingerprint, trigger (`app_open`, `tracking_added`, `manual`), optional app_id, started_at, finished_at, transient `running` or final status (`completed`, `partially_completed`, `failed`), Library snapshot ID/outcome, error_code, and per-game outcomes. Each planned item has outcome `success`, `failed`, `timed_out`, or `not_processed`. Enforce at most one running row per user; retain the result for replay with the same idempotency key. Per-game attempt timestamps support fair dispatch across large Tracking Lists.

**GuideStepProgress (`guide_step_progress`):** user_id, guide_id, guide_version, step_id, completed, server_updated_at, server_sequence. This is canonical current progress, separate from `steam_achievement_state` and `manual_achievement_state`.

**GuideProgressOperationHistory:** detailed audit/recovery record for an accepted operation, including operation_id, request identity/payload, server receipt timestamp/sequence, and resulting canonical state. Retain for 90 days from server receipt while the account is active, then delete automatically. This history is not the canonical source of current progress.

**GuideProgressIdempotency:** one minimal record per accepted `(user_id, operation_id)`, containing the complete request identity/payload, original operation receipt timestamp/sequence, original canonical result including its timestamp/sequence, and response-contract version needed to reproduce the original response exactly. Retain while the account exists; this record is separate from 90-day history and is deleted on account deletion. Do not retain client/device metadata or unrelated request data.

## 8. Initial API contract proposal

Illustrative routes, subject to review:
- `POST /api/v1/auth/steam/login` — begins OpenID and returns the Steam authorization URL.
- `GET /api/v1/auth/steam/callback` — browser callback; validates OpenID and redirects with a short-lived handoff code and state.
- `POST /api/v1/auth/steam/exchange` — exchanges the code and app verifier for the 30-day app session.
- `POST /api/v1/auth/logout`
- `DELETE /api/v1/account` — immediately disable the account and revoke all sessions; cancel sync; synchronously delete `manual_achievement_state`, `guide_step_progress`, detailed operation history, minimal idempotency records, and server-side pending guide-progress operations before responding; delete Steam-derived data synchronously where possible, otherwise complete pending cleanup within 30 days. A `202` may represent remaining Steam-derived cleanup only.
- `GET /api/v1/me`
- `GET /api/v1/library?snapshot_id=<optional>&cursor=<optional>&limit=<optional>` — latest persisted complete accessible Library snapshot with explicit per-game support/stale status and `snapshot_id`; never calls Steam.
- `GET /api/v1/me/tracked-games`, `PUT`/`DELETE /api/v1/me/tracked-games/{app_id}`, and `PUT /api/v1/me/tracked-games/order` — separate owned-game tracking membership and display order.
- `GET /api/v1/games` — public, fixture-backed pilot catalog.
- `GET /api/v1/games/{app_id}`
- `GET /api/v1/games/{app_id}/achievements/catalog` — public fixture-backed achievement definitions only; does not include player progress.
- `GET /api/v1/games/{app_id}/achievements` — authenticated `steam_achievement_state` and `manual_achievement_state` read.
- `GET /api/v1/games/{app_id}/guides` — public guide summaries for supported games; unsupported games return `404 game_not_supported`.
- `GET /api/v1/achievements/{app_id}/{api_name}/guide?version=<optional>` — authenticated detail response combines guide content and canonical current-user step progress for the selected/current guide version.
- `POST /api/v1/sync` — synchronous app-open, supported tracking-added, or single supported tracked-game refresh; no background trigger. Persist an app-open Library snapshot and return its ID with separate Library/game item outcomes and a global run status. The Android client fetches the snapshot using `GET /library`.
- `GET /api/v1/sync/status/{run_id}`
- `PUT`/`DELETE /api/v1/me/games/{app_id}/achievements/{api_name}/manual` — create/update or clear the user's `manual_achievement_state`.
- `PUT /api/v1/me/guides/{guide_id}/versions/{guide_version}/steps/{step_id}/progress` — idempotent server-authoritative `guide_step_progress` with server-receipt-time LWW and sequence tie-breaker; offline clients retain operations locally until acknowledged.
- Sync does not enqueue a background Steam job in the MVP. Offline guide-progress delivery is independent and never triggers Steam calls.

Use pagination where appropriate, consistent error responses, and API versioning.
Keep public guide/catalog reads distinct from authenticated user library/progress routes. Enforce ownership for all user-specific reads and writes.
The concise JSON request/response defaults are recorded in [ADR-005](docs/decisions/ADR-005-api-contract.md); callback security is recorded in [ADR-003](docs/decisions/ADR-003-auth-session.md).

Achievement-state reads and `manual_achievement_state` mutations require an owned supported App ID; unsupported games do not expose achievement state or manual achievement tracking.

The initial catalog contract returns only the four pilot entries in documented order and marks the response `data_source: "fixture"`. It does not imply Steam API availability, user ownership, playtime, or artwork; unavailable artwork and metadata timestamps are `null` until permitted data is established.

## 9. Security, privacy, reliability
- Steam Web API key is backend-only and supplied through environment variables/secrets.
- Never commit credentials, session secrets, or private user data.
- Never request/store Steam password.
- Validate OpenID responses and callback parameters server-side.
- Use HTTPS for session exchange and Steam API calls. Session token is opaque, expires after 30 days, and is stored in Android Keystore-backed encrypted storage; only its hash is stored server-side. Logout revokes only the current application session; the MVP has no refresh flow and no separate account or Steam disconnect operation. Session expiration does not trigger account deletion.
- Minimize personal data and explain Steam privacy limitations.
- Retrieve Steam data only through the approved synchronization triggers: app opening, adding a supported game to Tracking, or explicitly requesting a per-game refresh. Do not make Steam requests through any other trigger; document stored data, retention, and storage country before collection. On account deletion, stop processing and delete `manual_achievement_state`, `guide_step_progress`, detailed history, idempotency records, and server-side pending guide-progress operations before responding. Retain minimal non-identifying operational logs for 30 days. Provide account deletion; there is no separate disconnect operation in the MVP.
- Steam synchronization is limited to app-open, Tracking-add, and explicit per-game refresh. No periodic or automatic background Steam requests are made.
- `DELETE /api/v1/account` disables the account and revokes all sessions before canceling sync. It immediately deletes `manual_achievement_state`, `guide_step_progress`, detailed operation history, idempotency records, and server-side pending guide-progress operations without retention or anonymization; these deletions complete before either `204` or `202`. Steam-derived cleanup may return `202 deletion_pending` and retry at startup/hourly, completing within 30 days. Delayed offline guide-progress operations are rejected after revocation and deleted from the client outbox.
- Run Android and backend locally for development, use SQLite and mocked Steam responses by default, and keep local secrets in an ignored environment file. Do not provision cloud services for the MVP.
- Add timeouts, at most one transient retry with backoff per Steam call, caching, and rate limits.
- Enforce per-user authorization on all user-specific endpoints.
- Do not log secrets or unnecessary personal data.

## 10. Risks and open questions

| Risk | Mitigation |
|---|---|
| Steam privacy blocks library/stats | Public-data MVP; explain limitations |
| Steam API limits/outages | Cache, backoff, sync status, manual retry |
| Some games lack accessible stats | Clearly show unavailable state |
| Guide rights vary by source/item | Rights review, links, and original summaries |
| No guide exists | Explicit missing-guide state |
| Free hosting changes | Develop locally first; hosting is later decision |
| Large guide corpus is costly to curate | Start with a small pilot set |
| Large tracked-game sets may exceed one run's budget | Bounded app-open sweep, oldest-attempt-first ordering, explicit not-processed outcomes, and retries only on a later app open or explicit refresh |
| OpenID does not grant private-data access | Explain the privacy boundary; represent unavailable data distinctly |
| User-entered achievement annotations can differ from Steam observations | Keep `manual_achievement_state` separate from `steam_achievement_state` and `guide_step_progress` |
| Steam data handling creates privacy obligations | Minimize stored data, stop processing on account deletion, delete user-specific state immediately and remaining Steam-derived data within 30 days, and publish storage/retention details |

## 11. MVP acceptance criteria
1. User connects a public Steam account without sharing password with the app. This acceptance criterion is conditional on the explicit decision regarding mandatory Steam sign-in and guest access, as recorded in §14.6.
2. App displays accessible Steam library.
3. Supported game displays achievement definitions and user unlock state when available.
4. Completion totals are correct when complete supported-game schema and player state are available; otherwise progress is explicitly unknown.
5. Curated guide claims link to evidence and display attribution, named reviewer, and verification date; reused material has documented rights clearance.
6. Missing guides are represented honestly.
7. App-open, Tracking-add, and per-game manual triggers follow revised ADR-004/005; there is no periodic or automatic background Steam sync. Runs respect the 15-minute per-user cooldown, one manual per-game bypass per window, and 30-second overall budget.
8. User sees last-sync status and can manually sync.
9. Backend secrets are absent from Android app and repository.
10. Automated tests cover mapping, sync, and authorization.
11. The complete accessible Library is distinct from the Tracking List; any owned game may be tracked. Unsupported games display `Not yet supported`, cannot synchronize achievements or access achievement guides, and achievement sync dispatches only for tracked supported pilot games.
12. `DELETE /api/v1/account` immediately disables access, revokes all sessions, cancels all sync, and deletes `manual_achievement_state`, `guide_step_progress`, detailed operation history, idempotency records, and server-side pending guide-progress operations before responding; a `202` may cover remaining Steam-derived cleanup, completed within 30 days. Delayed offline guide-progress operations are rejected after revocation.
13. Achievement reads expose `steam_achievement_state` and `manual_achievement_state` separately; both remain independent from `guide_step_progress`. Unavailable/incomplete Steam data remains unknown. Steam synchronization never overwrites `manual_achievement_state` or `guide_step_progress`.
14. App-open sync refreshes/persists the accessible Library then tracked supported pilot games; Tracking-add and manual refresh request exactly one supported tracked game. Unsupported/untracked games are not sent to Steam achievement calls. The client fetches the returned Library snapshot ID through a GET that makes no provider request.
15. Per-user locking permits at most one active sync. Global sync outcomes are `completed`, `partially_completed`, or `failed`; individual Library/game items are `success`, `failed`, `timed_out`, or `not_processed`. Repeating an idempotency key and payload replays the same run/result; key reuse with a different payload and conflicting in-flight requests return documented conflicts without starting duplicate work.
16. An authenticated guide detail response returns its content and canonical per-step progress for the selected version; a new device can reconstruct progress from that response without operation history.
17. `guide_step_progress` operations use per-user IDs bound to the complete request identity, server-receipt LWW with a monotonic sequence tie-breaker, and canonical responses. Detailed history expires after 90 days; a separate minimal idempotency record is retained for the account lifetime. Same-payload retries return the original result even after history expiry; ID reuse with a different request returns `409 Conflict`. Account deletion immediately removes `manual_achievement_state`, `guide_step_progress`, history, idempotency records, and pending guide-progress operations, and delayed offline operations are rejected. Steam-derived data, including `steam_achievement_state`, follows the existing deletion process and is deleted within 30 days.

Phase 1 may begin with mocked Steam/OpenID responses only. Live Steam API/OpenID validation and guide-source rights review are gates before real external integration; API keys, external accounts, and live requests each require explicit human approval.

## 12. Decisions and ADRs

The following accepted records capture the current MVP defaults. Remaining implementation and Phase 0 gates are listed in `ROADMAP.md`.

- [ADR-001: Independent achievement and guide-step states](docs/decisions/ADR-001-achievement-state.md)
- [ADR-002: Unavailable Steam data](docs/decisions/ADR-002-data-availability.md)
- [ADR-003: OpenID and app sessions](docs/decisions/ADR-003-auth-session.md)
- [ADR-004: Sync contract](docs/decisions/ADR-004-sync.md)
- [ADR-005: API boundaries](docs/decisions/ADR-005-api-contract.md)
- [ADR-006: Persistence and guide provenance](docs/decisions/ADR-006-persistence-provenance.md)
- [ADR-007: Privacy and zero-budget operations](docs/decisions/ADR-007-privacy-operations.md)
- [ADR-008: Android Design System](docs/decisions/ADR-008-android-design-system.md)

## 13. Delivery principle
This is intent and constraints, not authorization to code. Agents must review the specification, identify ambiguities, propose architecture decisions, and wait for explicit human approval before implementation.

## 14. Product direction consolidation (2026-12-14)

### 14.1 Status and precedence

This section records the product-owner-stated direction supplied for this consolidation. It distinguishes:

- **Current baseline:** product and technical decisions already in this specification, `AGENTS.md`, and accepted ADRs. Accepted ADRs remain authoritative.
- **Owner-stated direction:** requirements directly stated in the new product brief. Where these add to or conflict with the current baseline, they are recorded as direction but are not treated as an approved MVP or architecture change.
- **Proposal or future possibility:** ideas explicitly described as possible, future, or undecided. Discussion is not approval.
- **Unresolved:** a decision that needs clarification or explicit approval before it can guide implementation.

ADR-004 through ADR-007 have since been revised, with traceability to superseded decisions where applicable. ADR-001 through ADR-003 and ADR-008 remain unchanged. The updated sync policy does not authorize API-key creation, external-account connection, live Steam/OpenID requests, new production dependencies, external services, or guide-source collection.

### 14.2 Owner-stated product requirements

#### Account, library, and tracking

- The intended first-use flow is welcome, mandatory Steam sign-in (no guest mode), import of the complete Steam library, selection of games to track, and dashboard. Use Steam authentication; never ask for or store Steam passwords. Mandatory sign-in is an owner-stated product direction, but is not yet an approved change to the current MVP gate; see §14.6.
- Use backend-validated Steam OpenID. OpenID authenticates identity but does not grant access to private Steam data.
- Treat the **Library** (the complete accessible set of games Steam reports as owned) and **Tracking List** (games the player intends to complete) as separate concepts. Any owned game may be tracked, including unsupported games. Unsupported entries display `Not yet supported` and cannot synchronize achievements or access achievement guides. Users should add/remove tracked games at any time and manually reorder them. Automatic sorting by criteria such as progress, recent activity, or completion percentage is desired. A 100%-complete game remains tracked until the user removes it. A game with no Steam achievements may still be tracked but must not show an achievement completion percentage or achievement-specific statistics. General progression guides for non-pilot games are a future, unapproved idea; unsupported games have no guide access in the MVP.
- Initially focus on the user's own library. Discovery and recommendations are future possibilities, not MVP commitments.

#### Achievement state and synchronization

- `steam_achievement_state` is authoritative for official achievements. Keep it separate from `manual_achievement_state` and `guide_step_progress`. Neither `manual_achievement_state` nor `guide_step_progress` changes `steam_achievement_state`. When Steam confirms a newly unlocked achievement, the application may offer the user the option to mark its associated guide steps as completed. This behavior is a proposed product feature and is not part of the approved MVP baseline. It requires an explicit product decision before implementation.
- Present locked/unlocked state only when supported by a complete, successful Steam result. Preserve the last known state offline and when Steam is unavailable; show its last-sync time and make possible staleness clear. Represent successful, partial, failed, unavailable, and timed-out outcomes explicitly.
- The approved policy refreshes the complete accessible Library on app open and synchronizes achievements only for tracked supported pilot games. Adding a game to Tracking requests that game's sync; per-game refresh affects only the selected game; removal stops future calls. There is no periodic or automatic background Steam sync. Cooldown, manual bypass, budget, cancellation, and large-list behavior are defined in revised ADR-004.

#### Achievement browsing and guide use

- Default to one achievement list with name search. Add categories only where reliable, relevant source data supports them; do not invent categories. Advanced achievement filters are not wanted initially.
- The requested initial completion percentage counts all game achievements, including DLC achievements and DLCs the user may not own. Preserve base-game versus DLC origin when available. When new DLC achievements appear, update the total and recalculate progress; a previously complete game may consequently fall below 100%. A future version may add separate base-game/DLC percentages and a DLC tab. Steam schema coverage and the interpretation of DLC ownership remain subject to source validation.
- Achievement information may grow to include guide availability/generation status, difficulty, global Steam rarity, rarity relative to the same game, prerequisites, and warnings. Difficulty and rarity are different. A 1–5 difficulty rating may be supported by skill, time, RNG, missables, complexity, and multiplayer dimensions. A global game-completion score such as 1–10 is only a future possibility.
- Guides are shared globally, not personalized/generated separately for each user. A guide may include a short summary, difficulty/rarity, prerequisites, warnings and spoiler cues, interactive steps, expandable details, relevant media/resources, and source references. Sections are conditional; not every guide needs all of them.
- Save step completion automatically and let users update multiple steps later. Normal guide mode retains full detail. A simplified optional Game Mode should foreground the current step and provide quick navigation/progress controls. Users should control spoiler disclosure globally and per step; possible levels are no spoilers, moderate spoilers, and full solution.
- A separate, flexible per-game progression guide is desired in the broader product direction. It may group stages, parallel objectives, dependencies only where required, missable warnings, related achievements, and links to achievement guides. Give it a separate game-page entry point and avoid forcing users who want one achievement to use it. Its MVP timing is unresolved.
- Review spoiler levels during guide authoring; do not rely on AI alone to infer spoiler severity.

#### Guide research, generation, feedback, and maintenance

- The proposed AI-assisted workflow researches multiple candidate sources, evaluates reliability, compares claims, surfaces contradictions, and marks uncertainty rather than inventing answers. Output must be original summaries, not copied content; retain source links, claim-level provenance, and evidence of rights/licensing. Reuse existing guides, reviewed knowledge, and cached research where suitable. Popular games may be prepared in advance; otherwise generate a missing guide on demand.
- Cost is a major objective: prefer free/open-source models where practical, consider self-hosting only with its real operating costs accounted for, generate only when needed, avoid unnecessary regeneration, and reuse each generated guide globally. Generation may take minutes or wait in a queue. A failed job can be retried; duplicate jobs for the same achievement should be avoided. The intended priority is achievements not yet unlocked by users, then rarity and difficulty, then collective demand, and arrival order as a tie-breaker. Add a fairness mechanism so high-demand games cannot monopolize the queue.
- Enqueue guide generation when a user opens a guide-less achievement, let the user continue browsing, and show queued, processing, completed, or failed status. Do not enqueue duplicate jobs. Prioritize achievements not yet unlocked by users, then rarity and difficulty, then collective demand, and arrival order as a tie-breaker. Do not compromise quality for speed. Publish only supported steps; if evidence is insufficient, mark the guide `Incomplete`, and do not publish an empty guide. These generation and publication details are not part of the current MVP baseline: human review, rights clearance, and the roadmap's curation requirements still apply until explicitly reconciled.
- Guide-step completion is distinct from community validation. A Steam unlock does not prove that the guide was followed. The proposed per-step states are `Not validated`, `Community validated`, and `Under Review`. Each user counts once per step, with equal initial weight. One report creates an alert; multiple independent reports or contradictory evidence can move the step into review. A single user cannot invalidate an established guide. Users may report incorrect steps and suggest improvements, but cannot directly edit validated guides. AI may analyze reports and suggest revisions, but must not automatically approve every suggestion. Preserve guide version history and source provenance.
- Reputation weighting is a future possibility, not an initial requirement. Do not create a complex reputation system or reward contribution volume over quality.
- The proposed maintenance process monitors only selected sources, tracks guide versions/outdated status, and lets users report incorrect/outdated steps. A relevant source change may mark an affected guide `Under Review`; keep its prior version available. Reassess affected steps/guides only. A source change triggers review, not automatic rewriting or publishing; require review and validation before replacement. Access and source terms may make monitoring infeasible; see §14.6.

#### Offline use, storage, and local retention

- Offline use is an important desired experience: cache tracked-game achievement data, fetch guides on first open rather than pre-downloading all guides, keep opened guides available offline, and explain when an unopened guide needs Internet. Allow offline `guide_step_progress` updates, preserve pending changes in a local outbox until acknowledged, and deliver them when connectivity returns. Steam sync and new guide generation require Internet. On account deletion, clear the initiating device's outbox; other offline devices must clear it when they next observe revocation or receive `401 account_deleted`.
- When a game leaves the Tracking List, the proposed initial cache retention period is seven days; re-adding the game during that period should reuse cached data, and expired guide/cache data should be removed. Personal achievement history and relevant profile statistics should remain. This is separate from account deletion, which remains governed by ADR-006/007.
- Users should see total storage, usage by category and game, clear all or per-game cache, and confirm what will be removed. A configurable storage limit is requested. Cache clearing must not remove `manual_achievement_state`, `guide_step_progress`, or personal history. Retention boundaries, pending-write conflict handling, and how this interacts with account deletion remain unresolved.

#### Cross-device progress, ratings, and achievement celebrations

- The approved source of truth for `guide_step_progress` is the server. Offline operations are retained locally until acknowledged and delivered independently from Steam synchronization. Operation IDs are unique per user and bound to guide, version, step, and completion value. Server receipt timestamps determine Last Write Wins; a monotonic server sequence breaks equal-timestamp ties. Authenticated guide reads return guide content and canonical per-step progress. Detailed operation history is retained 90 days while active; minimal idempotency records remain for the account lifetime and preserve exact replay results after history expiry. Account deletion removes `manual_achievement_state`, `guide_step_progress`, and both operation-record classes. This applies only to guide-step progress operations, never `steam_achievement_state`.
- Achievement rarity is based on Steam's global unlock percentage. Overall game-completion difficulty is requested as a hybrid 1–10 model: an AI estimate and community ratings contribute to the final rating and must be clearly distinguished. Users may submit one active rating per game and update it; optionally they rate skill, time, RNG, missables, multiplayer, and complexity. Anyone may rate, but a rating by a user with every achievement unlocked (confirmed by Steam) carries more weight. Do not present community ratings as representative until sufficient data exists. The rating threshold, aggregation formula, AI provenance, and data availability remain open.
- When a sync first detects newly unlocked achievements, show an in-app notification and a small celebration on the game page. Celebrate rare unlocks individually, group common unlocks, and do not repeat celebrations on later syncs. No push notification is requested for the MVP; the rarity threshold and presentation details remain unresolved.

#### Dashboard, profile, and settings

- The intended dashboard emphasizes the Tracking List, with completion/progress indicators, followed by a compact level/XP summary, recent activity, and access to Library and Profile. Primary navigation is Home, Library, Profile. Guides are reached from games/achievements, not a separate primary destination. A permanent side drawer is not desired.
- Settings should be one page with grouped Appearance, Account, Synchronization, Guides/spoilers, Storage, About/licenses, and Support options.
- Provide one global player level and XP system, not per-game levels. Per-game status is represented by completion percentage, unlocked/remaining achievements, rarity, difficulty, and completion state. Detailed statistics belong in Profile; a personal profile should summarize the platinum journey, completed games, hardest achievements, and rare achievements. Public profiles and social features are future possibilities, not MVP requirements; revisit privacy and community visibility later.

#### XP, cosmetics, completion, onboarding, and visual direction

- Possible XP sources are Steam-confirmed achievements, game completion, guide use/completion, and useful community contributions. Quality matters more than volume; accepted corrections, confirmed useful reports, and meaningful validations are examples. Prevent repetitive/exploitable farming. Never sell XP, levels, or achievement rarity.
- The intended level curve ranges from accessible early levels to long-term advanced levels and exceptional highest levels; exact formulas and thresholds are unresolved.
- Cosmetic rewards may be earned through progression and must remain purely visual. The application is intended to remain free, with all essential functionality free. Optional paid cosmetics and voluntary support (including donations or optional recurring support) are possible revenue sources, not approved implementation scope. Avoid aggressive monetization or constant payment prompts. Advertising has not been approved.
- At 100% completion, a brief, dismissible, non-intrusive celebration may show game/artwork, completion and achievement/rarity counts, completion time if available, XP, and a cosmetic reward if applicable. Retain the summary in profile history.
- Keep onboarding short and contextual: do not require all preferences up front; explain advanced features when first used.
- Provide both traditional guide mode (full list, expandable steps, checkboxes) and Game Mode (current-step focus, quick navigation, simple controls, fewer distractions). Both modes share the same progress.
- Visual direction is Dark Neon with a minimal/gaming hybrid: blue-black/charcoal, violet/electric-blue accents, gold for unlocked achievements, restrained effects, and accessible contrast. Support Dark, Light, and System Default. Existing ADR-008 accepts the foundation, themes, and accessibility requirements but explicitly defers gradients/glow; that conflict is listed in §14.4.
- Do not commit to push notifications in the MVP. How guide-generation notifications should work is undecided. Discovery/recommendations, social features, global platinum difficulty, reputation weighting, and expanded cosmetics remain future possibilities.

### 14.3 MVP, candidate scope, and future possibilities

| Classification | Scope |
|---|---|
| **Approved MVP baseline** | Android and Steam only; complete accessible Library; achievement/achievement-guide support limited to the four pilots; any owned Library game may be tracked; unsupported games display `Not yet supported` and cannot sync achievements or access achievement guides; mocked provider/OpenID behavior during Phase 1; curated, English, structured guides with traceable sources and separate factual/rights review; independent `steam_achievement_state`, `manual_achievement_state`, and `guide_step_progress`; app-open, supported Tracking-add, and per-game sync for tracked supported games only; no periodic/scheduled background Steam sync; 30-second budget, bounded retries, cooldown, locking and idempotency; server-authoritative guide_step_progress with receipt-time LWW, sequence tie-breaker, cross-device reads, 90-day detailed operation history, account-lifetime minimal idempotency records, and account-deletion cleanup. Offline operation delivery must remain independent from Steam synchronization; its implementation mechanism and dependencies require explicit approval. |
| **Owner-stated direction still requiring scope reconciliation** | Mandatory sign-in/no guest mode as an app-access gate; expanded guide-generation/publication workflow; general progression guides; richer Game Mode and profile statistics; AI/community global difficulty; profile XP/levels and monetization; configurable storage management; detailed community moderation and source monitoring. |
| **Future phases / candidates** | AI-assisted on-demand/global guide generation and source monitoring; general progression guides; richer Game Mode and profile statistics; global XP/levels and cosmetic rewards; configurable storage management; detailed community moderation and difficulty aggregation; earned/optional paid cosmetics and voluntary project support. Sequence only after scope, technical, rights, privacy, and cost decisions. |
| **Explicitly deferred / excluded for MVP** | Push notifications; public profiles, friends, and social features; per-game levels; advanced achievement filters; global game-platinum difficulty beyond the proposed community/AI rating system; DLC-specific progress split/tab; advertising; unsupported or speculative guide instructions; unrestricted source scraping or reuse without permission. |
| **Unresolved decisions** | Whether mandatory sign-in and other product additions are in MVP; AI guide publication/source-rights/cost gates; rating formulas and minimum sample size; guide-review state mapping; measured capacity, alert thresholds, and ingress controls for account-lifetime idempotency records; storage cap and untracking cache retention; rarity thresholds for celebrations; exact XP/cosmetics economy; and generation-completion notification behavior. |

This is the decision register: the discovery direction is recorded as confirmed product intent, the accepted project/ADR baseline remains the current approved MVP, and future, deferred, and unresolved items are identified separately. Confirmed product intent does not itself revise an accepted ADR or approve implementation scope.

The approved achievement completion denominator includes all known base-game and DLC achievements, including DLC the user may not own. Provider-data coverage and completeness remain subject to validation; incomplete or unavailable data must not be presented as fully reliable achievement coverage or completion percentages.

### 14.4 Conflict report

| New direction | Existing decision or evidence | Required handling |
|---|---|---|
| Steam sign-in is mandatory before first launch access. | ADR-003 specifies the secure OpenID/session flow, but the current product journey says “Connect Steam” and the current implementation has no sign-in. Mandatory access is not established by the ADR. | Record as owner-stated direction; confirm whether it is an approved MVP gate and how private/unavailable library data is handled before implementation. |
| Import the complete accessible Library; sync achievements only for tracked supported pilots; no periodic/background Steam sync. | Revised ADR-004/005/007 and `AGENTS.md` define this policy and supersede the previous periodic model. | Implement against the revised ADRs. Offline guide-progress delivery is independent and never authorizes or triggers Steam calls. |
| Automatically enqueue and globally publish AI-generated guides when opened, optionally prebuilding popular games. | Current spec and roadmap make manual curation the default and defer AI drafting; guides require factual review, claim evidence, and separate rights clearance. ADR-006 requires traceable sources and independent rights/factual status. | Keep AI generation future/proposed. Resolve human review/publication gates, rights, operational cost, and queue scope before altering the guide workflow. |
| Add gradients/glow to Dark Neon. | Accepted ADR-008 explicitly defers gradients and glow effects. | Keep them deferred unless the accepted design decision is explicitly revised. |
| Make cross-device `guide_step_progress` server-authoritative with server-receipt-time Last Write Wins, unique operation IDs, canonical responses, and operation history. | Revised ADR-005/006/007 define read/write semantics, version isolation, operation identity, 90-day detailed history, account-lifetime minimal idempotency records, and deletion behavior. | Implement `guide_step_progress` separately from `steam_achievement_state` and `manual_achievement_state`. Measure durable idempotency-record growth and establish capacity-based monitoring and ingress controls before deployment; do not expire records while the account exists. |
| Use the DLC-inclusive achievement completion denominator and revise totals when DLC achievements are discovered. | ADR-005 defines the approved denominator as all known base-game and DLC achievements, including DLC the user may not own. The current synthetic fixture contains one sample definition per pilot and no DLC metadata. | Keep the approved denominator rule fixed. Validate Steam schema and player-state coverage; when provider data is incomplete or unavailable, do not imply that achievement coverage or completion percentages are fully reliable. Preserve base/DLC origin when evidence exists. |
| Replace the possible future 1–10 global game difficulty score with an AI estimate plus community rating and Steam-completion-weighted votes. | Existing §3 describes such a global score only as a future possibility; the implementation has no difficulty/rating data. | Record as owner direction for a future phase; decide model provenance, rating aggregation, minimum sample size, bias controls, and user-data policy before publishing scores. |
| Mark affected guides `Under Review` after source changes and keep the previous version. | Existing editorial vocabulary is `draft`, `needs_review`, `verified`, and `deprecated`; ADR-006 requires guide versioning and source provenance. | Preserve version history and review-before-replacement. Decide whether `Under Review` maps to existing `needs_review` or is a distinct state; do not change editorial/API states in this task. |
| Add profiles, XP, earned/paid cosmetics and voluntary support while maintaining a free product. | The current roadmap defers social/community features; paid cosmetics/support are not part of accepted MVP scope. The brief itself says monetization is possible and ads are not approved. | Treat monetization as an undecided future business decision; keep all essential functionality free as stated direction, and do not implement payments/ads without approval. |
| Retain local cache for seven days after untracking while preserving personal history. | Revised ADR-006/007 distinguish local cache, canonical `guide_step_progress`, 90-day operation history, account-lifetime idempotency records, and Steam-derived data. Account deletion immediately deletes all three state types and both operation-record classes; Steam-derived cleanup may take up to 30 days. | Keep these lifecycle events separate. Seven-day untracking retention and its interaction with personal achievement history still need approval; never retain user-specific state or operation records after account deletion. |
| Product spec lists seven ADRs while ADR-008 is accepted. | ADR-008 is accepted and already referenced in §6 and Phase 2 of the roadmap, but was omitted from the §12 list and the roadmap's “seven ADRs” wording. | Resolved: §12 lists ADR-001 through ADR-008, and `ROADMAP.md` no longer states a stale ADR count. No ADR changes were needed for this specific finding. |

### 14.5 Current implementation snapshot

The repository is an active development project with a fixture-backed application foundation, not the complete product described above. Implemented foundations include:

- Native Android application foundation using Kotlin and Jetpack Compose, integrated with the backend.
- FastAPI backend foundation with SQLite persistence and migrations.
- Fixture-backed game and achievement catalogs for Portal 2 (620), Stardew Valley (413150), Hades (1145360), and Terraria (105600).
- Android `MainActivity` and `HomeScreen` show backend health, the public fixture game catalog, and synthetic achievement definitions. The achievement UI labels definitions as synthetic and does not display player progress. Backend `main.py` mounts health, public game-catalog, and fixture achievement-catalog routes; `MockSteamProvider` returns synthetic schema/player-state fixtures, not live Steam data. Production functionality that remains unimplemented includes Steam authentication and live integration, Library import and synchronization, achievement synchronization, persistent `manual_achievement_state`, cross-device `guide_step_progress` persistence and offline delivery, curated guides, AI guide generation, community reports, profiles/XP, and monetization.
- The project has accepted designs/contracts for some future implementation (notably authentication, sync, API, privacy, provenance, and visual foundation). A documented design or fixture is not evidence that the feature is implemented or that external access is approved.
Implementation evidence inspected includes `android/app/src/main/java/com/platinumtracker/app/MainActivity.kt`, `home/ui/HomeScreen.kt`, catalog repositories and ViewModels, `backend/app/main.py`, `backend/app/api/games.py`, `backend/app/api/achievement_catalog.py`, `backend/app/catalog.py`, and `backend/app/integrations/steam/mock_provider.py`.

### 14.6 Unresolved product and policy questions

1. Is mandatory Steam sign-in/no guest mode an approved MVP requirement? Does it block all app access, and what should first launch show when library details are private or unavailable?
2. Which remaining owner-stated additions are MVP versus later phases—especially mandatory sign-in, AI guide generation, general progression guides, Game Mode, profile/XP, ratings, and community moderation?
3. If guide generation is explored, what human review is required before publication, what sources/access methods are permitted, what cost/latency is acceptable, and what controls govern retries and regeneration?
4. What notification experience, if any, should report guide-generation completion? Push is not approved.
5. Who reviews community suggestions/reports, what evidence and thresholds move one step into review, and how are duplicate, abusive, or contradictory reports handled without a reputation system?
6. Which sources permit selective change monitoring, and what rights/terms permit storing or reusing their content? A public URL alone does not establish access or reuse rights.
7. How do the proposed seven-day untracking cache retention and personal achievement history interact with account deletion? Detailed guide-progress operation history is fixed at 90 days while active; `steam_achievement_state`, `manual_achievement_state`, `guide_step_progress`, history, idempotency records, and pending guide-progress operations are deleted on account deletion.
8. What measured storage budget, alert thresholds, and request-rate controls are appropriate for account-lifetime idempotency records? Set these from measured operation volumes and capacity; never impose an arbitrary record-expiry period that weakens replay guarantees.
9. Can Steam data support base-game/DLC origin and player state for the requested denominator, including DLC the user does not own? What should the UI show when catalog coverage is incomplete?
10. What are AI difficulty provenance, community-rating aggregation/weighting, minimum sample size, Steam completion proof, and treatment of missing/conflicting data? Which source supplies completion time and rarity refreshes?
11. What do `Incomplete` guide completeness and `Under Review` map to in the existing editorial workflow?
12. What are the XP formula, level thresholds, contribution-quality rules, profile visibility defaults, and privacy controls?
13. Are cosmetic rewards earned, sold, or both? Are paid cosmetics or voluntary support approved, and what payment/legal/operational constraints apply? Essential functionality remains free; XP/levels/rarity cannot be sold; ads remain unapproved.
14. What are default spoiler behavior and global/per-step preferences? What rarity threshold drives individual celebrations, and how are new common unlocks grouped without repeated presentations?

### 14.7 Proposed roadmap adjustment

The approved four-game support boundary, complete accessible Library, any-owned-game Tracking List, app-open-triggered, Tracking-add-triggered, and explicitly requested per-game Steam synchronization policy, and server-authoritative guide-progress contract are now the planning baseline in revised ADR-004/005/006/007. Preserve the mocked-only integration gate and curated-guide rights/review requirements. The proposed phases in `ROADMAP.md` remain candidates for the other discovery features; they are not blanket approval to implement AI generation, ratings, monetization, or other unresolved scope. Resolve §14.6 and obtain required approval before expanding those features.

### 14.8 Assumptions and risks

- “Steam is the source of truth” applies to official Steam unlock state only; it does not establish API availability, data completeness, player ownership, guide-step completion, or rights to third-party content.
- A Tracking List is a user intent concept, not a substitute for Steam ownership. Cached/local values must remain visibly distinct from current Steam observations and synthetic fixtures.
- “Free/open-source” does not mean zero hosting, compute, moderation, storage, legal, or maintenance cost. AI generation and selective source monitoring can create material operating and policy risk.
- Seven-day cache retention after untracking is a proposal, not an approved data-retention policy. It must not weaken immediate processing stop, immediate guide-progress deletion, or account-deletion rules in ADR-006/007.
- Proposed social/profile, contribution, and XP features create privacy, abuse, moderation, and incentive risks; no public visibility or reward model is assumed.
- Game imagery, completion times, rarity values, difficulty ratings, and media require a reliable source and appropriate access/use rights. Do not fabricate or imply verification.
