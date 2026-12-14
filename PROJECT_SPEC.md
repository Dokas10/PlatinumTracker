# Platinum Tracker — Initial Product & Technical Specification

**Version:** 0.2 | **Status:** Planning only | **Product direction consolidated:** 2026-12-14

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

This table describes the current project baseline. New requirements and ideas captured in §14 are separately classified as owner-stated direction, proposed future scope, or unresolved; recording them here does not approve an MVP or architecture change.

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

The following accepted records capture the current MVP defaults. Remaining implementation and Phase 0 gates are listed in `ROADMAP.md`.

- [ADR-001: Steam and manual achievement state](docs/decisions/ADR-001-achievement-state.md)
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

No accepted ADR is changed by this consolidation. In particular, the detailed requirements below do not authorize a live Steam/OpenID request, API-key creation, new production dependency, external service, or guide-source collection.

### 14.2 Owner-stated product requirements

#### Account, library, and tracking

- The intended first-use flow is welcome, mandatory Steam sign-in (no guest mode), import of the complete Steam library, selection of games to track, and dashboard. Use Steam authentication; never ask for or store Steam passwords. Mandatory sign-in is an owner-stated product direction, but is not yet an approved change to the current MVP gate; see §14.4.
- Use backend-validated Steam OpenID. OpenID authenticates identity but does not grant access to private Steam data.
- Treat the **Library** (the complete set of games Steam reports as owned) and **Tracking List** (games the player intends to complete) as separate concepts. Users should add/remove tracked games at any time and manually reorder them. Automatic sorting by criteria such as progress, recent activity, or completion percentage is desired. A 100%-complete game remains tracked until the user removes it. A game with no Steam achievements may still be tracked and have a general progression guide, but must not show an achievement completion percentage or achievement-specific statistics.
- Initially focus on the user's own library. Discovery and recommendations are future possibilities, not MVP commitments.

#### Achievement state and synchronization

- Steam-observed unlock state is authoritative for official achievements. Keep it separate from manual achievement and guide-step progress. Manual progress must not alter Steam state; a Steam unlock may offer to mark associated guide steps complete, but the user can decline.
- Present locked/unlocked state only when supported by a complete, successful Steam result. Preserve the last known state offline and when Steam is unavailable; show its last-sync time and make possible staleness clear. Represent successful, partial, failed, unavailable, and timed-out outcomes explicitly.
- The new direction specifies library refresh for all owned games, but achievement synchronization only for games on the Tracking List. Opening the app refreshes the library and synchronizes tracked games; adding a game to Tracking starts its achievement sync, and removing it stops future achievement sync. A manual pull-to-refresh synchronizes only the selected game. Do not periodically synchronize in the background. Retry only on the next app open or an explicit refresh; preserve last-successful data and do not block app use when Steam is unavailable.
- This sync direction conflicts with ADR-004's accepted periodic opt-in WorkManager behavior and its library-plus-owned-pilot default scope. Until the product/architecture decision and ADR reconciliation are approved, the accepted ADR remains authoritative; see §14.4.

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

- Offline use is an important desired experience: cache tracked-game achievement data, fetch guides on first open rather than pre-downloading all guides, keep opened guides available offline, and explain when an unopened guide needs Internet. Allow offline step updates, preserve pending changes, and sync them when connectivity returns. Steam sync and new guide generation require Internet.
- When a game leaves the Tracking List, the proposed initial cache retention period is seven days; re-adding the game during that period should reuse cached data, and expired guide/cache data should be removed. Personal achievement history and relevant profile statistics should remain. This is separate from account disconnect/deletion, which remains governed by ADR-006/007.
- Users should see total storage, usage by category and game, clear all or per-game cache, and confirm what will be removed. A configurable storage limit is requested. Cache clearing must not remove manual progress or personal history. Retention boundaries, pending-write conflict handling, and how this interacts with account deletion remain unresolved.

#### Cross-device progress, ratings, and achievement celebrations

- The requested source of truth for manual guide-step progress is the server, with progress synchronized across devices. Preserve offline edits locally, resolve concurrent edits to the same step using server-timestamp Last Write Wins, and retain operation history for audit/recovery. This applies only to guide-step progress, never Steam achievement state. It is a new data-consistency requirement and is not an accepted persistence/API decision; see §14.4.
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
| **MVP baseline already documented** | Android and Steam only; four pilot games; mocked provider/OpenID behavior during Phase 1; synthetic fixtures clearly labelled; backend-controlled Steam integration gated by approval and validation; curated, English, structured guides with traceable sources and separate factual/rights review; separate Steam and manual state; app-open/manual sync plus opt-in, disabled-by-default WorkManager sync under ADR-004; accessible/unavailable data represented explicitly. |
| **Confirmed discovery direction; delivery status pending** | Mandatory sign-in/no guest mode; complete Library separated from Tracking List; tracked-game add/remove/order and tracking-triggered achievement sync; tracked-game-only achievement updates and no periodic background sync; offline guide progress with cross-device server state; DLC-inclusive completion percentage; step-level interaction, validation and reporting; in-app new-achievement celebrations; and global game difficulty/community ratings. These decisions are explicitly stated in the discovery brief. Several conflict with accepted ADRs or expand the approved MVP, so they require scope/ADR reconciliation before implementation. |
| **Future phases / candidates** | AI-assisted on-demand/global guide generation and source monitoring; general progression guides; richer Game Mode and profile statistics; global XP/levels and cosmetic rewards; configurable storage management; detailed community moderation and difficulty aggregation; earned/optional paid cosmetics and voluntary project support. Sequence only after scope, technical, rights, privacy, and cost decisions. |
| **Explicitly deferred / excluded for MVP** | Push notifications; public profiles, friends, and social features; per-game levels; advanced achievement filters; global game-platinum difficulty beyond the proposed community/AI rating system; DLC-specific progress split/tab; advertising; unsupported or speculative guide instructions; unrestricted source scraping or reuse without permission. |
| **Unresolved decisions** | Whether the owner-stated additions are in MVP; the sync-contract changes; approval/publication gates for generated guides; rating formulas and minimum sample size; guide-review state mapping; offline conflict/history retention; storage cap and retention policy; rarity thresholds for celebrations; exact XP and cosmetics economy; and generation-completion notification behavior. |

This is the decision register: the discovery direction is recorded as confirmed product intent, the accepted project/ADR baseline remains the current approved MVP, and future, deferred, and unresolved items are identified separately. Confirmed product intent does not itself revise an accepted ADR or approve implementation scope.

### 14.4 Conflict report

| New direction | Existing decision or evidence | Required handling |
|---|---|---|
| Steam sign-in is mandatory before first launch access. | ADR-003 specifies the secure OpenID/session flow, but the current product journey says “Connect Steam” and the current implementation has no sign-in. Mandatory access is not established by the ADR. | Record as owner-stated direction; confirm whether it is an approved MVP gate and how private/unavailable library data is handled before implementation. |
| Import the complete Library but synchronize achievements only for tracked games; tracking changes initiate/stop sync; never periodically sync in background. | ADR-004 specifies library refresh followed by owned pilot achievements, opt-in periodic WorkManager, and a single-game explicit sync. It does not specify track/untrack-triggered sync. | This is a direct product/ADR conflict, not a resolved interpretation. Keep ADR-004 as the implementation baseline until it is explicitly revised and related API contracts are updated. |
| Automatically enqueue and globally publish AI-generated guides when opened, optionally prebuilding popular games. | Current spec and roadmap make manual curation the default and defer AI drafting; guides require factual review, claim evidence, and separate rights clearance. ADR-006 requires traceable sources and independent rights/factual status. | Keep AI generation future/proposed. Resolve human review/publication gates, rights, operational cost, and queue scope before altering the guide workflow. |
| Add gradients/glow to Dark Neon. | Accepted ADR-008 explicitly defers gradients and glow effects. | Keep them deferred unless the accepted design decision is explicitly revised. |
| Make cross-device guide-step progress server-authoritative with server-timestamp Last Write Wins and operation history. | Current API/ADR set does not define guide-step progress synchronization or conflict resolution. ADR-006 requires explicit versioned migrations and traceability but does not choose this sync model. | Treat as proposed data-consistency behavior requiring architecture/contract review and human approval; do not change API/schema or ADR in this product task. |
| Count all achievements, including DLC achievements for DLCs the user does not own; revise totals when DLC arrives. | Existing spec/ADR contracts require valid schemas and complete player state but do not define DLC inclusion or provenance. Current synthetic fixture contains one sample definition per pilot and no DLC metadata. | Record the requested product rule, but validate what Steam schema and player-state data expose; clarify total/percentage meaning when DLC state is unavailable. Preserve base/DLC origin when evidence exists. |
| Replace the possible future 1–10 global game difficulty score with an AI estimate plus community rating and Steam-completion-weighted votes. | Existing §3 describes such a global score only as a future possibility; the implementation has no difficulty/rating data. | Record as owner direction for a future phase; decide model provenance, rating aggregation, minimum sample size, bias controls, and user-data policy before publishing scores. |
| Mark affected guides `Under Review` after source changes and keep the previous version. | Existing editorial vocabulary is `draft`, `needs_review`, `verified`, and `deprecated`; ADR-006 requires guide versioning and source provenance. | Preserve version history and review-before-replacement. Decide whether `Under Review` maps to existing `needs_review` or is a distinct state; do not change editorial/API states in this task. |
| Add profiles, XP, earned/paid cosmetics and voluntary support while maintaining a free product. | The current roadmap defers social/community features; paid cosmetics/support are not part of accepted MVP scope. The brief itself says monetization is possible and ads are not approved. | Treat monetization as an undecided future business decision; keep all essential functionality free as stated direction, and do not implement payments/ads without approval. |
| Retain local cache for seven days after untracking while preserving personal history. | ADR-006/007 require user-specific Steam-derived data deletion within 30 days after account deletion and specify minimal operational-log retention. The brief concerns untracking, not account deletion. | Keep these lifecycle events separate. Define cache versus personal-history data and purge behavior before implementation; account-deletion requirements remain unchanged. |
| Product spec lists seven ADRs while ADR-008 is accepted. | ADR-008 is accepted and already referenced in §6 and Phase 2 of the roadmap, but was omitted from the §12 list and the roadmap's “seven ADRs” wording. | This documentation update adds ADR-008 to §12 and replaces the stale count phrasing in `ROADMAP.md`; no ADR content changes. |

### 14.5 Current implementation snapshot

The repository is a planning-stage, fixture-backed vertical slice, not the complete product described above:

- Android `MainActivity` and `HomeScreen` currently show backend health, a public fixture game catalog, and synthetic achievement definitions. The achievement UI explicitly labels its definitions as synthetic and does not display player progress.
- Backend `main.py` currently mounts health, public game-catalog, and fixture achievement-catalog routes. The catalog contains the four pilot App IDs. `MockSteamProvider` returns synthetic schema/player-state fixtures, not live Steam data.
- The inspected Android/backend implementation does not provide Steam sign-in, a user-owned library, a Tracking List, Steam-observed player achievement state, manual progress, sync, guide content/progress, offline guide storage, guide generation, community reports, profile/XP, or monetization.
- The project has accepted designs/contracts for some future implementation (notably authentication, sync, API, privacy, provenance, and visual foundation). A documented design or fixture is not evidence that the feature is implemented or that external access is approved.

Implementation evidence inspected includes `android/app/src/main/java/com/platinumtracker/app/MainActivity.kt`, `home/ui/HomeScreen.kt`, catalog repositories and ViewModels, `backend/app/main.py`, `backend/app/api/games.py`, `backend/app/api/achievement_catalog.py`, `backend/app/catalog.py`, and `backend/app/integrations/steam/mock_provider.py`.

### 14.6 Unresolved product and policy questions

1. Is mandatory Steam sign-in/no guest mode an approved MVP requirement? Does it block all app access, and what should first launch show when library details are private or unavailable?
2. Is the owner-stated sync change approved as a revision to ADR-004: import the complete library but sync achievements only for tracked games, trigger sync on track/untrack changes, and remove periodic background sync? How should non-pilot games and active/in-flight work be handled?
3. Which owner-stated additions are approved for the MVP versus later phases? This is especially important for tracking-list management, DLC-inclusive totals, offline pending writes, Game Mode, step validation, ratings, profile/XP, and general progression guides.
4. If guide generation is explored later, what human review is required before global publication, what sources/access methods are permitted, what cost/latency is acceptable, and what controls govern priority, fairness, retries, and regeneration?
5. What notification experience, if any, should report guide-generation completion? Push is not approved.
6. Who reviews community suggestions/reports, what evidence and thresholds move one step into review, and how are duplicate, abusive, or contradictory reports handled without a reputation system?
7. Which sources permit selective change monitoring, and what rights/terms permit storing or reusing their content? A public URL alone does not establish access or reuse rights.
8. How are offline guide-step changes merged across devices or with later edits? Which data is cache, manual progress, history, or Steam-derived data; how do seven-day untracking retention and account deletion interact?
9. Is server-timestamp Last Write Wins the accepted conflict rule for cross-device manual guide progress, and what operation-history retention/recovery policy applies? This needs an explicit data/API architecture decision.
10. Can Steam data support base-game and DLC origin, ownership, and player state reliably for the requested all-achievements denominator? What should the UI show when DLC state is unavailable?
11. What are the AI difficulty provenance, community-rating aggregation/weighting, minimum sample size, Steam completion proof, and treatment of missing/conflicting data? Which source supplies completion time and rarity refreshes?
12. What do `Incomplete` guide completeness and `Under Review` map to in the existing editorial workflow? Are they separate completeness/review fields or new editorial states?
13. What are the XP formula, level thresholds, contribution-quality rules, profile visibility defaults, and privacy controls?
14. Are cosmetic rewards earned, sold, or both? Are paid cosmetics or voluntary support approved at all? If so, what payment/platform, legal, tax, and operational constraints apply? Essential functionality remains free; XP/levels/rarity cannot be sold; ads remain unapproved.
15. What are the default spoiler level and behavior of global versus per-step preferences? What is the rarity threshold for individual celebrations, and how are newly unlocked achievements grouped without repeat presentations?

### 14.7 Proposed roadmap adjustment

Keep the accepted roadmap, mocked-only phase, sync contract, and curated guide workflow intact until the owner resolves §14.6 and obtains any required human scope/architecture approvals. The proposed phases in `ROADMAP.md` sequence the new direction as candidates; they are not approved delivery commitments. A product-scope decision gate must precede implementation of the new requirements. The only correction to the existing roadmap baseline is replacing the stale “seven ADRs” wording with “accepted ADRs.”

### 14.8 Assumptions and risks

- “Steam is the source of truth” applies to official Steam unlock state only; it does not establish API availability, data completeness, player ownership, guide-step completion, or rights to third-party content.
- A Tracking List is a user intent concept, not a substitute for Steam ownership. Cached/local values must remain visibly distinct from current Steam observations and synthetic fixtures.
- “Free/open-source” does not mean zero hosting, compute, moderation, storage, legal, or maintenance cost. AI generation and selective source monitoring can create material operating and policy risk.
- Seven-day cache retention after untracking is a proposal, not an approved data-retention policy. It must not weaken immediate processing stop or account deletion rules in ADR-006/007.
- Proposed social/profile, contribution, and XP features create privacy, abuse, moderation, and incentive risks; no public visibility or reward model is assumed.
- Game imagery, completion times, rarity values, difficulty ratings, and media require a reliable source and appropriate access/use rights. Do not fabricate or imply verification.
