# Platinum Tracker — Initial Product & Technical Specification

**Version:** 0.1 | **Status:** Planning only

## 1. Product vision
Platinum Tracker helps Steam players complete games to 100% by combining their Steam library and achievement progress with structured, curated achievement guides.

It should answer: which games are owned; which achievements remain; how to unlock each achievement; whether it is missable or requires a particular playthrough; and which next steps help avoid replaying a game.

## 2. Confirmed product decisions

| Topic | Decision |
|---|---|
| Platform | Android |
| Android | Kotlin + Jetpack Compose |
| Guide model | Curated, structured, step-by-step |
| Sources | Mixed: Steam Community guides, game wikis, IGN and other credible sources |
| Guide language | English for MVP |
| Sync | Automatic on app open plus periodic background sync |
| Sync behavior | Synchronous backend request; 15-minute per-user cooldown; one explicit manual bypass per cooldown window |
| Background sync consent | Opt-in, disabled by default; revocable in Settings. App-open and manual sync remain available without it. |
| App session | Single-use 2-minute handoff; opaque session expires after 30 days; Android token stored in Keystore-backed encrypted storage |
| Development | Supervised; human approval before implementation milestones and merges |
| Budget | Zero-cost tools/services where feasible |
| Backend | Python + FastAPI |
| Local persistence | Room on Android; SQLite for local backend development |
| Future database | PostgreSQL-compatible design |
| Local development | Android/backend run locally; backend SQLite; Steam responses mocked by default; local secrets file ignored by version control |

## 3. MVP scope

### Steam account and library
- Associate a Steam account using Steam OpenID.
- Obtain SteamID64; never ask for or store the Steam password.
- Import owned games where Steam privacy settings and API access permit.
- Show game name, app ID, playtime when available, and permitted artwork.
- Explain when private profile/game details prevent retrieval.
- Keep Steam Web API credentials on the backend only.
- Disconnect revokes the app session and stops account processing immediately; delete user-specific Steam-derived data within 30 days.

**Initial limitation:** support publicly accessible Steam profile/game details first. Do not promise access to private libraries.

**Pilot game scope (Phase 0):** four candidate titles exercise varied guide and achievement workflows. Their Steam store pages list Steam achievements; this does not guarantee that the Web API will return a usable schema or player state. Validate each through permitted API checks before implementation commitments. Record inaccessible cases rather than silently substituting assumptions.

| Candidate | Steam App ID | Pilot purpose |
|---|---:|---|
| Portal 2 | 620 | Narrative puzzle and co-op; [Steam page](https://store.steampowered.com/app/620/) |
| Stardew Valley | 413150 | Long-running, multi-system progression; [Steam page](https://store.steampowered.com/app/413150/) |
| Hades | 1145360 | Roguelite progression and repeated-run guidance; [Steam page](https://store.steampowered.com/app/1145360/) |
| Terraria | 105600 | Sandbox progression and broad achievement set; [Steam page](https://store.steampowered.com/app/105600/) |

The pilot validates integration and curation effort; it does not promise a complete guide for every achievement. Set guide coverage targets only after measuring review effort and rights clearance. See the [Phase 0 validation checklist](docs/phase0-validation-checklist.md); all endpoint and source-rights checks remain pending.

**MVP sync scope:** app-open or opted-in background sync refreshes the accessible library first, then achievements for owned pilot App IDs 620, 413150, 1145360, and 105600 in that order. A user may explicitly request one owned game at a time; that request refreshes only that game and never fans out.

### Achievement tracker
- Retrieve each supported game's achievement schema.
- Retrieve player achievement state when Steam makes it available.
- Show name, description, icon where available, unlocked state, and unlock time where available.
- Show unlocked count, total count, and completion percentage.
- Return Steam-observed and manual achievement states separately; neither state overwrites or masks the other. Calculate Steam completion only with a valid schema and complete player state; otherwise return unknown progress without a percentage.
- Allow manual completion notes/status when Steam data is unavailable; clearly distinguish manual from Steam-confirmed state.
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

### Automatic synchronization
- Trigger sync on app open/resume subject to connectivity and cooldown.
- Use WorkManager for periodic best-effort background sync only after explicit opt-in; default off. Settings revocation cancels scheduled and in-flight background work and disables backend acceptance of background-triggered requests. App-open and manual sync remain available.
- `POST /api/v1/sync` is synchronous, with a 30-second overall budget, a 5-second timeout per Steam call, and at most one retry for transient failures.
- A sync without `app_id` processes the library and owned pilot games; a request with one owned `app_id` processes only that game. The per-user database lock coalesces concurrent work; clients send an `Idempotency-Key` and duplicate behavior follows ADR-004/005.
- Enforce a 15-minute cooldown from each accepted sync. App-open and periodic requests observe it; allow one explicit Sync Now bypass per user per cooldown window. Accepting a bypass starts a new cooldown window.
- Reject a second manual bypass in the active window and return the next eligible sync time.
- Return a run ID, overall `complete`/`partial`/`timed_out`/`cancelled` status, and per-game outcomes including `failed`, `timed_out`, `cancelled`, and `not_processed`.
- Stop dispatching work when the overall budget expires; preserve completed results and let the user retry subject to cooldown.
- Make sync idempotent and safe to retry.
- Cache and rate-limit Steam API calls on the backend.
- Show last successful sync and errors.
- Avoid excessive polling; do not promise real-time updates.
- Provide manual Sync Now as a fallback.
- Keep manual status separate from Steam-observed state; sync never overwrites it.
- Treat app-open and manual sync as primary. Periodic WorkManager sync is best-effort and may be delayed or skipped by Android.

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

### Automatic sync
1. App resumes.
2. Sync coordinator checks network, last sync, and pending work.
3. Backend refreshes eligible Steam data.
4. App updates Room cache and UI.
5. WorkManager periodically requests refresh only after explicit user opt-in and when constraints permit; app-open sync remains available without this consent.

### Guide unavailable
Show an explicit “Guide not available yet” state and permitted external links where available. Never invent instructions.

## 6. Proposed architecture

### Components
- Android: Kotlin, Jetpack Compose, ViewModel/StateFlow, Coroutines/Flow, an approved HTTP client, Room, WorkManager.
- Backend: Python, FastAPI, Pydantic.
- Backend persistence: SQLite locally; PostgreSQL-compatible schema for future hosting.
- Use explicit, versioned migrations and UTC timestamps; no hosted database is provisioned for the MVP.
- Steam: backend-only Web API adapter and OpenID relying-party flow.
- Guide workflow: manual curation by default; source-specific adapters only where access and reuse rules are documented. No unrestricted generic scraper.
- Editorial status (draft, needs_review, verified, deprecated) is separate from rights clearance.
- Start as one Android application and one backend deployment. Organize by feature/domain/data boundaries; add modules or infrastructure only when an identified need and human approval justify them.
- Pending account-deletion cleanup retries at startup and hourly in the backend process; no external queue or scheduler is required.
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

**User:** internal UUID, unique SteamID64, created_at, last_login_at, disconnected_at/deletion_requested_at where applicable.

**UserPreference:** user_id, background_sync_enabled (default `false`), updated_at.

**AppSession:** user_id, server-side token hash, created_at, expires_at (30 days), revoked_at. No refresh flow in the MVP.

**Game:** Steam App ID, name, optional artwork URL, metadata_updated_at.

**UserGame:** user_id, app_id, playtime_minutes, last_played_at, last_synced_at.

**AchievementDefinition:** app_id, achievement API name, display name, description, icon URLs, schema_updated_at. Unique `(app_id, api_name)`.

**UserAchievement:** user_id, app_id, achievement API name, nullable Steam-observed unlocked state/unlock time and observation time, nullable manual state/notes and update time. Preserve both independently; no Steam response is not a locked result.

**AchievementGuide:** id, app_id, achievement API name, language (`en` for MVP), summary, ordered steps/claims, missable status, difficulty/playthrough notes, spoiler level, editorial status, reviewer, verification date, version, created_at, updated_at.

**GuideSource:** id, source name/type, canonical URL, author/publisher, access date, attribution, rights basis/license or permission evidence, permitted uses, rights review date. Link sources to claims they support; keep factual verification and rights clearance separate.

**SyncRun:** id, user_id, idempotency_key, request_fingerprint, started_at, finished_at, status (`running`, `complete`, `partial`, `timed_out`, `cancelled`), library outcome, error_code, items_updated, per-game outcomes. Enforce at most one running row per user; retain the result for replay with the same idempotency key.

## 8. Initial API contract proposal

Illustrative routes, subject to review:
- `POST /api/v1/auth/steam/login` — begins OpenID and returns the Steam authorization URL.
- `GET /api/v1/auth/steam/callback` — browser callback; validates OpenID and redirects with a short-lived handoff code and state.
- `POST /api/v1/auth/steam/exchange` — exchanges the code and app verifier for the 30-day app session.
- `POST /api/v1/auth/logout`
- `DELETE /api/v1/account` — disable account, revoke sessions, cancel sync, and delete user-specific Steam data (synchronously where possible; otherwise pending cleanup, no later than 30 days).
- `PUT /api/v1/me/settings/background-sync` — record explicit background-sync opt-in/revocation.
- `GET /api/v1/me/settings/background-sync` — read the persisted consent setting (default off).
- `GET /api/v1/me`
- `GET /api/v1/library`
- `GET /api/v1/games` — public, fixture-backed pilot catalog.
- `GET /api/v1/games/{app_id}`
- `GET /api/v1/games/{app_id}/achievements/catalog` — public fixture-backed achievement definitions only; does not include player progress.
- `GET /api/v1/games/{app_id}/achievements` — authenticated Steam-observed and manual progress read.
- `GET /api/v1/games/{app_id}/guides`
- `GET /api/v1/achievements/{app_id}/{api_name}/guide`
- `POST /api/v1/sync` — synchronous; run ID and per-game outcomes, with the timeouts and cooldown policy above.
- `GET /api/v1/sync/status/{run_id}`
- `PUT`/`DELETE /api/v1/me/games/{app_id}/achievements/{api_name}/manual` — create/update or clear the user's manual state.
- Sync does not enqueue a background job in the MVP.

Use pagination where appropriate, consistent error responses, and API versioning.
Keep public guide/catalog reads distinct from authenticated user library/progress routes. Enforce ownership for all user-specific reads and writes.
The concise JSON request/response defaults are recorded in [ADR-005](docs/decisions/ADR-005-api-contract.md); callback security is recorded in [ADR-003](docs/decisions/ADR-003-auth-session.md).

The initial catalog contract returns only the four pilot entries in documented order and marks the response `data_source: "fixture"`. It does not imply Steam API availability, user ownership, playtime, or artwork; unavailable artwork and metadata timestamps are `null` until permitted data is established.

## 9. Security, privacy, reliability
- Steam Web API key is backend-only and supplied through environment variables/secrets.
- Never commit credentials, session secrets, or private user data.
- Never request/store Steam password.
- Validate OpenID responses and callback parameters server-side.
- Use HTTPS for session exchange and Steam API calls. Session token is opaque, expires after 30 days, and is stored in Android Keystore-backed encrypted storage; only its hash is stored server-side. Logout/disconnect revokes it immediately; the MVP has no refresh flow.
- Minimize personal data and explain Steam privacy limitations.
- Retrieve Steam data only at the user's request; document stored data, retention, and storage country before collection. Retain needed Steam-derived data while connected; on disconnect stop processing immediately and complete deletion within 30 days (the MVP deletes before the endpoint reports success). Retain minimal non-identifying operational logs for 30 days. Provide account unlinking/deletion.
- Periodic background sync requires explicit opt-in, defaults off, and is revoked through Settings; app-open and manual sync remain available.
- `DELETE /api/v1/account` disables the account and revokes sessions before canceling sync. It returns `204` after synchronous deletion or `202 deletion_pending` with a deadline if cleanup must retry at service startup/hourly. Complete deletion within 30 days.
- Run Android and backend locally for development, use SQLite and mocked Steam responses by default, and keep local secrets in an ignored environment file. Do not provision cloud services for the MVP.
- Add timeouts, bounded retries with backoff, caching, and rate limits.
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
| Background sync is not exact-time | WorkManager constraints and last-sync timestamp |
| OpenID does not grant private-data access | Explain the privacy boundary; represent unavailable data distinctly |
| Manual state can conflict with Steam state | Store the two sources separately |
| Steam data handling creates privacy obligations | Minimize stored data, stop processing on disconnect, delete within 30 days, and publish storage/retention details |

## 11. MVP acceptance criteria
1. User connects a public Steam account without sharing password with the app.
2. App displays accessible Steam library.
3. Supported game displays achievement definitions and user unlock state when available.
4. Completion totals are correct.
5. Curated guide claims link to evidence and display attribution, named reviewer, and verification date; reused material has documented rights clearance.
6. Missing guides are represented honestly.
7. App-open and WorkManager sync respect a 15-minute cooldown; one manual bypass is allowed per window. Sync returns explicit partial and timeout outcomes within its 30-second overall budget.
8. User sees last-sync status and can manually sync.
9. Backend secrets are absent from Android app and repository.
10. Automated tests cover mapping, sync, and authorization.
11. Periodic background sync is disabled by default; it is scheduled only after explicit opt-in, and revocation immediately cancels scheduled/in-flight background work and prevents later background calls. App-open and manual sync remain available.
12. `DELETE /api/v1/account` immediately disables access, revokes sessions, cancels all sync, and removes user-specific Steam data synchronously or within 30 days; pending deletion is visible and retried.
13. Achievement reads expose Steam-observed and manual states separately; unavailable/incomplete Steam data remains unknown and never overwrites manual state.
14. Unscoped sync refreshes the accessible library then only owned pilot games (620, 413150, 1145360, 105600) in order; an explicit request refreshes exactly one owned game and does not fan out.
15. Per-user locking permits at most one active sync. Repeating an idempotency key and payload replays the same run/result; key reuse with a different payload and conflicting in-flight requests return documented conflicts without starting duplicate work. Partial, timeout, cancellation, and not-processed outcomes are explicit.

Phase 1 may begin with mocked Steam/OpenID responses only. Live Steam API/OpenID validation and guide-source rights review are gates before real external integration; API keys, external accounts, and live requests each require explicit human approval.

## 12. Decisions and ADRs

The following accepted records capture the MVP defaults. Remaining implementation and Phase 0 gates are listed in `ROADMAP.md`.

- [ADR-001: Steam and manual achievement state](docs/decisions/ADR-001-achievement-state.md)
- [ADR-002: Unavailable Steam data](docs/decisions/ADR-002-data-availability.md)
- [ADR-003: OpenID and app sessions](docs/decisions/ADR-003-auth-session.md)
- [ADR-004: Sync contract](docs/decisions/ADR-004-sync.md)
- [ADR-005: API boundaries](docs/decisions/ADR-005-api-contract.md)
- [ADR-006: Persistence and guide provenance](docs/decisions/ADR-006-persistence-provenance.md)
- [ADR-007: Privacy and zero-budget operations](docs/decisions/ADR-007-privacy-operations.md)

## 13. Delivery principle
This is intent and constraints, not authorization to code. Agents must review the specification, identify ambiguities, propose architecture decisions, and wait for explicit human approval before implementation.
