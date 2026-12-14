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
| Development | Supervised; human approval before implementation milestones and merges |
| Budget | Zero-cost tools/services where feasible |
| Backend | Python + FastAPI |
| Local persistence | Room on Android; SQLite for local backend development |
| Future database | PostgreSQL-compatible design |

## 3. MVP scope

### Steam account and library
- Associate a Steam account using Steam OpenID.
- Obtain SteamID64; never ask for or store the Steam password.
- Import owned games where Steam privacy settings and API access permit.
- Show game name, app ID, playtime when available, and permitted artwork.
- Explain when private profile/game details prevent retrieval.
- Keep Steam Web API credentials on the backend only.

**Initial limitation:** support publicly accessible Steam profile/game details first. Do not promise access to private libraries.

### Achievement tracker
- Retrieve each supported game's achievement schema.
- Retrieve player achievement state when Steam makes it available.
- Show name, description, icon where available, unlocked state, and unlock time where available.
- Show unlocked count, total count, and completion percentage.
- Allow manual completion notes/status when Steam data is unavailable; clearly distinguish manual from Steam-confirmed state.
- Handle games without Steam achievements or unavailable schemas.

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

Keep Steam achievement metadata, Platinum Tracker guide content, and external source references distinct.

### Library and dashboard
- List imported games and show achievement completion and remaining count.
- Filter by all, in progress, completed, and not started where data supports it.
- Allow favourites/pinned games.
- Show game details, achievements, and guide availability.

### Automatic synchronization
- Trigger sync on app open/resume subject to connectivity and cooldown.
- Use WorkManager for periodic best-effort background sync, respecting Android execution constraints.
- Make sync idempotent and safe to retry.
- Cache and rate-limit Steam API calls on the backend.
- Show last successful sync and errors.
- Avoid excessive polling; do not promise real-time updates.
- Provide manual Sync Now as a fallback.
- Do not silently overwrite manual status; define a conflict policy.

## 4. Out of scope for MVP
- PlayStation, Xbox, Epic, GOG, Nintendo, or other platform integrations.
- Automatic game-state detection while playing.
- Desktop companion, social feed, leaderboards, chat, subscriptions, ads.
- AI-generated guides shown without human/source validation.
- Guaranteeing every Steam game has a complete guide.
- Scraping sources that prohibit automated access or reuse.

## 5. Primary user journeys

### Connect Steam
1. User chooses Connect Steam.
2. Android opens backend-controlled Steam OpenID flow in browser/custom tab.
3. Steam authenticates the user.
4. Backend validates OpenID and obtains SteamID64.
5. App receives a short-lived application session, not a Steam API key.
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
5. WorkManager periodically requests refresh when constraints permit.

### Guide unavailable
Show an explicit “Guide not available yet” state and permitted external links where available. Never invent instructions.

## 6. Proposed architecture

### Components
- Android: Kotlin, Jetpack Compose, MVVM, Coroutines/Flow, Retrofit/OkHttp, Room, WorkManager.
- Backend: Python, FastAPI, Pydantic.
- Backend persistence: SQLite locally; PostgreSQL-compatible schema for future hosting.
- Steam: backend-only Web API adapter and OpenID relying-party flow.
- Guide ingestion: source-specific adapters; no unrestricted generic scraper.
- Editorial workflow: draft → review → verified → deprecated.
- Tests: Android unit/UI tests where practical; backend pytest and API contract tests.

### Android module proposal
Start small; introduce modules only when ownership/dependency boundaries justify them:
- `:app` — entry point, navigation host, dependency graph.
- `:core:common` — shared result/error types.
- `:core:model` — domain models.
- `:core:network` — Retrofit clients and DTOs.
- `:core:database` — Room entities, DAOs, migrations.
- `:core:datastore` — preferences and session metadata.
- `:feature:library`
- `:feature:game`
- `:feature:achievements`
- `:feature:guides`
- `:feature:settings`

### Backend package proposal
- `api/` — versioned routes.
- `auth/` — Steam OpenID and app sessions.
- `integrations/steam/` — Steam client, DTOs, mapping, rate limiting.
- `games/`, `achievements/`, `guides/`, `sources/`, `sync/`.
- `persistence/` — models and repositories.
- `tests/` — unit, integration, contract tests.

## 7. Initial data model

Conceptual only; review before implementation.

**User:** internal UUID, unique SteamID64, created_at, last_login_at.

**Game:** Steam App ID, name, optional artwork URL, metadata_updated_at.

**UserGame:** user_id, app_id, playtime_minutes, last_played_at, last_synced_at.

**AchievementDefinition:** app_id, achievement API name, display name, description, icon URLs, schema_updated_at. Unique `(app_id, api_name)`.

**UserAchievement:** user_id, app_id, achievement API name, unlocked, unlock_time, status_origin (`steam` or `manual`), last_synced_at.

**AchievementGuide:** id, app_id, achievement API name, language (`en` for MVP), summary, ordered steps, missable status, difficulty/playthrough notes, spoiler level, editorial status, last_verified_at, created_at, updated_at.

**GuideSource:** id, guide_id, source name/type, canonical URL, attribution, accessed_at, verified_at, usage/permission notes.

**SyncRun:** id, user_id, started_at, finished_at, status, error_code, items_updated.

## 8. Initial API contract proposal

Illustrative routes, subject to review:
- `GET /api/v1/auth/steam/login`
- `GET /api/v1/auth/steam/callback`
- `POST /api/v1/auth/logout`
- `GET /api/v1/me`
- `GET /api/v1/library`
- `GET /api/v1/games/{app_id}`
- `GET /api/v1/games/{app_id}/achievements`
- `GET /api/v1/games/{app_id}/guides`
- `GET /api/v1/achievements/{app_id}/{api_name}/guide`
- `POST /api/v1/sync`
- `GET /api/v1/sync/status`

Use pagination where appropriate, consistent error responses, and API versioning.

## 9. Security, privacy, reliability
- Steam Web API key is backend-only and supplied through environment variables/secrets.
- Never commit credentials, session secrets, or private user data.
- Never request/store Steam password.
- Validate OpenID responses and callback parameters server-side.
- Use HTTPS when deployed and short-lived app sessions.
- Minimize personal data and explain Steam privacy limitations.
- Add timeouts, bounded retries with backoff, caching, and rate limits.
- Enforce per-user authorization on all user-specific endpoints.
- Do not log secrets or unnecessary personal data.

## 10. Risks and open questions

| Risk | Mitigation |
|---|---|
| Steam privacy blocks library/stats | Public-data MVP; explain limitations |
| Steam API limits/outages | Cache, backoff, sync status, manual retry |
| Some games lack accessible stats | Clearly show unavailable state |
| Guide rights vary by source | Source registry, terms review, links, original summaries |
| No guide exists | Explicit missing-guide state |
| Free hosting changes | Develop locally first; hosting is later decision |
| Large guide corpus is costly to curate | Start with a small pilot set |
| Background sync is not exact-time | WorkManager constraints and last-sync timestamp |

## 11. MVP acceptance criteria
1. User connects a public Steam account without sharing password with the app.
2. App displays accessible Steam library.
3. Supported game displays achievement definitions and user unlock state when available.
4. Completion totals are correct.
5. Curated guide displays source attribution and verification metadata.
6. Missing guides are represented honestly.
7. App-open and WorkManager sync paths support cooldown/retry.
8. User sees last-sync status and can manually sync.
9. Backend secrets are absent from Android app and repository.
10. Automated tests cover mapping, sync, and authorization.

## 12. Delivery principle
This is intent and constraints, not authorization to code. Agents must review the specification, identify ambiguities, propose architecture decisions, and wait for explicit human approval before implementation.
