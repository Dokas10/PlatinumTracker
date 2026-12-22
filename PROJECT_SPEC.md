# Platinum Tracker — Initial Product & Technical Specification

**Version:** 0.2 | **Status:** Active development | **Last reconciliation:** M4.2.1

## 1. Product vision
Platinum Tracker helps Steam players complete games to 100% by combining their Steam library and achievement progress with structured, curated achievement guides.

It should answer: which games are owned; which achievements remain; how to unlock each achievement; whether it is missable or requires a particular playthrough; and which next steps help avoid replaying a game.

**M4.1.2 — approved scope.** [PRODUCT_VISION](PRODUCT_VISION.md#6-approved-technical-decisions) records T01–T09. They supersede conflicting discovery proposals in §14. T10–T12 are deferred, P34 is open and Questbound is a commercial finalist only. Platinum Tracker remains the technical name. Approval covers documentation only.

### M4.2.1 — Approved technical requirements

The [Steam decision record](docs/real-steam-integration-proposal.md#8-approved-decisions-and-specification-gates) refines T01–T09. It settles only the questions explicitly addressed below. The baseline still uses fixtures. No implementation, credentials, infrastructure, external access or launch is authorized.

| ID | Requirement |
| --- | --- |
| M42-01 | Use one codebase with separate mock and Steam configurations, databases and session trust domains. The internal account UUID governs ownership. Reject invalid configuration at startup. Disable mock authorization in real mode. Never convert accounts, transfer progress or fall back to mock. A valid integration shutdown must preserve logout and account deletion. |
| M42-02 | Use an evaluated OpenID 2.0 library and an external browser. Stop if no suitable library exists. Verify assertions server-side, bind Android, browser and attempt securely, prevent login substitution and persist replay protection across workers and restarts. Retain the reference-only custom scheme subject to validation, verified HTTPS, S256 PKCE and all existing lifetimes. |
| M42-03 | At both initial disablement and final deletion, invalidate outstanding anonymous attempts globally and identified attempts and handoffs for the deleted account only. Preserve other accounts’ sessions and bound attempts. Unrelated anonymous users may temporarily have to restart sign-in. Never retain identifying tombstones. Monitor aggregate impact and review before scaling. |
| M42-04 | Use one backend-only operator key. Never accept player credentials or keys. Prefer local development and obtain a domain only if required. Prefer EU production hosting. Publish the privacy policy before real use. Persist the global daily call count across workers and restarts, including retries. Warn at 50,000, alert at 75,000 and suspend further Steam Web API calls at 90,000. |
| M42-05 | Keep Steam, manual and guide progress independent. Use complete Steam evidence for the base plus DLC denominator. Incomplete evidence means unknown current completion. Identify each set by a deterministic hash of sorted achievement identifiers. Deduplicate milestones by account, game and set. Shared schemas are initially valid for 24 hours. Refresh only during authorized sync. Expired or incomplete schemas cannot establish new milestones. |
| M42-06 | Persist explicit reactivation before requesting sync. Enforce five active slots transactionally. When full, the player chooses which game to pause. Dispatch sequentially, prioritizing never-synchronized games, then oldest attempt, then Tracking order. A manual bypass starts a new 15-minute window with the bypass already consumed. At quota exhaustion, degrade without queuing automatic Steam work. |
| M42-07 | Use Keystore-backed protection, isolate data by internal UUID and exclude sensitive data from backups. Atomically persist step progress and its outbox operation. Deliver only in the foreground with a validated session for that UUID. Retry transient delivery failures with exponential backoff and jitter, first retry after 5–10 seconds, maximum delay five minutes. Preserve idempotency and reconcile with authoritative server progress. |
| M42-08 | Start with Android planning and apply the design system from the first implementation. Complete mock authentication and multi-user safeguards before independent experiments. Validate Steam before full Library and Tracking implementation. Use the Product Owner first, then two or three volunteers only with authorization. Stop at any cost, security or privacy risk or terms incompatibility. An alpha remains conditional. P34 is open. |

**Delivery order.** Follow the [roadmap](ROADMAP.md) from Android design and mock authentication through D51, separate authentication, data and performance experiments, then separately approved integration before full Library and Tracking. Sync and history precede Journey and guides, offline delivery and visual consolidation. Alpha is optional.

The product direction in §14 records additional product-owner requirements and ideas. It does not silently change the approved MVP or accepted architecture. Existing project invariants and accepted ADRs remain authoritative where a conflict is identified.

## 2. Confirmed product decisions

| Topic | Decision |
|---|---|
| Platform | Android |
| Android | Kotlin + Jetpack Compose |
| Guide model | Curated, structured, step-by-step |
| Sources | Mixed: Steam Community guides, game wikis, IGN and other credible sources |
| Guide language | English for MVP |
| Steam sync | Synchronization can be triggered by app opening, adding or reactivating a supported game in Tracking, or explicitly requesting a per-game refresh. |
| Sync behavior | Synchronous backend request; 30-second overall budget, 5-second per-call timeout, at most one transient retry, 15-minute per-user cooldown and one manual bypass per user per window, still consumed after restarting the window |
| Sync scope | Full accessible Library. Active supported journeys on app open, one game on addition/reactivation, manual refresh in any tracked state. |
| Authentication gate | Authentication is required from first launch before any application functionality; no guest mode is supported. |
| Authentication TTLs | Login attempt: 10 minutes from creation, with expired records retained for 24 hours; single-use authentication handoff: 2 minutes; authenticated session: 30 days; Android token stored in Keystore-backed encrypted storage |
| Development | Supervised; human approval before implementation milestones and merges |
| Budget | Zero-cost tools/services where feasible |
| Backend | Python + FastAPI |
| Local persistence | Room on Android; SQLite for local backend development |
| Future database | PostgreSQL-compatible design |
| Local development | Android/backend run locally; backend SQLite; Steam responses mocked by default; local secrets file ignored by version control |

This table describes the current project baseline. New requirements and ideas captured in §14 are separately classified as owner-stated direction, proposed future scope, or unresolved; recording them here does not approve an MVP or architecture change.

## 3. MVP scope

### Steam account and library
- Require an authenticated session before first launch access to the Library, Tracking, or any other application functionality. Guest mode is not supported. Phase 1 uses mocked authentication only; this does not authorize live Steam/OpenID requests.
- Associate a Steam account using Steam OpenID.
- Obtain SteamID64; never ask for or store the Steam password.
- Import owned games where Steam privacy settings and API access permit.
- Show game name, app ID, playtime when available, and permitted artwork.
- Explain when private profile/game details prevent retrieval.
- Keep Steam Web API credentials on the backend only.
- The MVP has no separate account or Steam disconnect operation. Successful server logout revokes only the current session and preserves account data. See M42-07 for local cleanup. Account deletion immediately disables the account, revokes all sessions, and stops further processing. Before a successful response, delete the account/authentication records and all user-specific records required for immediate deletion, including `manual_achievement_state`, `guide_step_progress`, detailed guide-progress operation history, guide-progress idempotency records, and server-side pending guide-progress operations. If mandatory synchronous deletion fails after deactivation and session revocation, durably persist a pending deletion operation before returning HTTP `503` with `error.code: "deletion_incomplete"`. Keep the account disabled, reject account-scoped operations, and automatically retry idempotently, including after server restarts; monitor failed attempts, pending-operation age, and repeated failures. Remove the pending operation when mandatory cleanup completes. Do not report successful deletion until mandatory cleanup completes; retain no authentication tombstone, revoked-session hash, or other identifying authentication record after successful deletion. Unknown, expired, or revoked tokens return HTTP `401 invalid_session`; Android ends the local session without inferring deletion and suspends pending operations until validated reauthentication to the same original account (T06). A `202` may represent remaining Steam-derived cleanup only, for no more than 30 days. No external queue, new infrastructure, or additional dependency is authorized for recovery.
- If an initial deletion transaction's commit outcome is uncertain, reconcile persisted state first: `active` plus no operation means the transaction did not start and a new deletion attempt may be considered; `deleting` plus an operation means it committed and that operation must be reused; `deleting` plus no operation is Decision 24's inconsistent state and follows Decision 25's fail-closed handling with existing generic server-error behavior; account and operation both absent means deletion is complete. Return HTTP `503 deletion_status_unknown` only when persisted state cannot be reliably determined. Never start a duplicate operation, begin cleanup without confirming the durable operation exists, or claim deletion started/completed while state is unknown.
- If the final transaction removing the account and pending deletion operation cannot be reconciled, return HTTP `503 deletion_finalization_unknown` with the approved response body in §8. Reconcile before retrying: absent account and operation means deletion completed; a `deleting` account with its operation resumes recovery; a `deleting` account without its operation is Decision 24's inconsistent state and follows Decision 25; an `active` account without an operation is the normal state and is not proof of completion. Never report success without confirmation, recreate the user, or reactivate the account.
- `status = active` with no pending deletion operation is normal; a new deletion request may begin the approved atomic transaction. `status = deleting` with a pending operation resumes recovery. `status = deleting` without a pending operation is inconsistent: fail closed, preserve its status, never reactivate it or recreate the operation, do not perform destructive cleanup or report completion, emit a sanitized operational error without identifiers, and require explicit reconciliation. Apply the existing generic server-error behavior; do not add a deletion-specific HTTP status or error code. Android handles this as a generic server error without treating the account as deleted, terminating the session, automatically retrying, or initiating another deletion request; explicit reconciliation is required before proceeding.

**Initial limitation:** support publicly accessible Steam profile/game details first. Do not promise access to private libraries.

**Supported game scope:** the complete accessible Steam Library may contain games beyond the pilot. Full achievement and achievement-guide support is initially limited to four pilot titles. Their Steam store pages list Steam achievements; this does not guarantee that the Web API will return a usable schema or player state. Validate each through permitted API checks before live integration. Record inaccessible cases rather than silently substituting assumptions. Other owned games remain visible with the label **Not yet supported** and are never sent for achievement synchronization or offered achievement guides. Only supported owned games can be tracked. Supported-catalog expansion is gradual.

| Candidate | Steam App ID | Pilot purpose |
|---|---:|---|
| Portal 2 | 620 | Narrative puzzle and co-op; [Steam page](https://store.steampowered.com/app/620/) |
| Stardew Valley | 413150 | Long-running, multi-system progression; [Steam page](https://store.steampowered.com/app/413150/) |
| Hades | 1145360 | Roguelite progression and repeated-run guidance; [Steam page](https://store.steampowered.com/app/1145360/) |
| Terraria | 105600 | Sandbox progression and broad achievement set; [Steam page](https://store.steampowered.com/app/105600/) |

The pilot validates integration and curation effort; it does not promise a complete guide for every achievement. Set guide coverage targets only after measuring review effort and rights clearance. See the [Phase 0 validation checklist](docs/phase0-validation-checklist.md); all endpoint and source-rights checks remain pending.

**T01 — Tracking.** Keep one tracking record per account and game. Only owned, supported games qualify. Other games stay in the complete accessible Library as `Not yet supported`. An interest list is deferred. Tracking state and completion are independent. The backend enforces at most five active journeys per account transactionally across devices.

| From | To | Condition |
| --- | --- | --- |
| Untracked | Active | Supported game and a free active slot |
| Active | Paused | Always allowed |
| Active or paused | Archived | At least one historical 100% completion verified by Steam for this account and game (T04), regardless of the current percentage |
| Paused or archived | Active | A free active slot |
| Any tracked state | Untracked | Non-destructive removal |

Without a verified historical milestone, an active journey can be paused and either state can be removed from Tracking, but neither can be archived. Completion never archives automatically. New achievements never reactivate an archived journey. Removal stops eligibility for new achievement requests. Keep manual progress, guide steps and verified milestones available on re-addition. Destructive reset is only a future possibility.

**T02 — Synchronization.** See ADR-004/005. Tracking changes and Steam sync require connectivity.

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
- Synchronization can be triggered by app opening, adding or reactivating a supported game in Tracking, or explicitly requesting a per-game refresh.
- On app open, refresh the complete accessible Library separately. Select only active supported games for achievements.
- After persisting an addition or explicit reactivation, request an achievement refresh for that game. Manual refresh works in any tracked state without changing state or taking an active slot.
- Recheck eligibility for the trigger before each new achievement request, including retries. Already issued requests may finish and persist results after pause, archive or removal. Continue other games. Sync never recreates or reactivates tracking.
- Account deletion takes precedence over dispatch and persistence. Never recreate deleted data. Preserve snapshots, ownership checks, budgets, cooldowns, concurrency limits and idempotency under [ADR-004](docs/decisions/ADR-004-sync.md) and [ADR-005](docs/decisions/ADR-005-api-contract.md). No periodic or background Steam sync.
- `POST /api/v1/sync` runs synchronously within a 30-second overall budget, with a 5-second timeout per Steam call and at most one transient retry. Identical in-flight requests may return `202`.
- Supported sync triggers observe the 15-minute per-user cooldown; one explicit per-game manual refresh may bypass it once per user per window. Acceptance restarts the 15-minute window with the bypass consumed. A cooldown-rejected supported track addition remains in Tracking and is eligible on the next app-open sweep or explicit refresh.
- Return global run status separately from planned-item outcomes: transient `running`, then final `completed` (all planned items succeeded), `partially_completed` (some succeeded and some failed, timed out, or were not processed), or `failed` (none succeeded). Library and eligible-game items independently report `success`, `failed`, `timed_out`, or `not_processed`; detailed Library privacy/unavailability remains in its `data_status` and error code.
- App-open always plans a Library refresh, even with no active supported games; a valid targeted sync plans exactly one supported tracked game. Reject invalid/no-op targeted requests before creating a run; never return a success-shaped empty run.
- Within the active supported selection, start with never-synchronized games, then prioritize the oldest attempt, use Tracking List order as a tie-breaker, and stop dispatching at the 30-second budget. Report remaining games as `not_processed`; a later app open or explicit refresh is the only retry mechanism.
- If a game is removed from Tracking during a run, do not start further Steam calls for it. A provider call already issued may finish and its observation may be stored; remaining work is `not_processed`. Account deletion prevents all remaining Steam calls and processing or persistence of in-flight results.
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
- Production AI, automatic guide publication, live game monitoring and advanced route optimization. Internal AI assistance requires human editorial and independent rights review.
- Guaranteeing every Steam game has a complete guide.
- Scraping sources that prohibit automated access or reuse.
- Interest lists, destructive progress resets and manual guide downloads. The MVP does not require a Trophy Room.

## 5. Primary user journeys

### Connect Steam
On first launch, an unauthenticated user must complete the authentication flow before accessing any application screen or feature. There is no guest-mode fallback. Phase 1 uses a clearly identified mock identity; real Steam/OpenID integration requires separate explicit approval.

Display static text on the authentication screen explaining initial support for Portal 2, Stardew Valley, Hades and Terraria. Authentication is mandatory before access. Onboarding is optional. Import the complete accessible Library after authentication. First authentication requires connectivity. Allow offline access until the local 30-day session expires, then require reauthentication. The backend remains authoritative. Devices cannot immediately detect remote revocation offline.

1. User chooses Connect Steam.
2. Android starts a backend-controlled Steam OpenID login attempt, receives its non-authorizing `attempt_id`, and opens the authorization URL in a browser/custom tab. Each attempt is valid for 10 minutes from creation; expired records are retained for 24 hours after expiry and then purged. The server validates expiry; client-side timers are not authoritative. Under Decision 29, retained-expired, unknown, and purged attempts all return the same HTTP `410 Gone` response with `error.code: "login_attempt_expired"` and the existing message, without revealing whether an attempt existed or was purged. Android abandons the attempt and starts a new one without clearing an existing authenticated session. Retention does not extend validity, and this response is not `401 invalid_session`.
3. In a real Steam flow, Steam authenticates the user. Phase 1 uses only a synthetic mock identity; it is not Steam verification and must always be presented as mock, never as a real Steam account.
4. Backend validates OpenID and obtains SteamID64.
5. The callback contains only the non-authorizing `attempt_id` or is bare. Android submits `attempt_id` and the PKCE verifier over verified HTTPS; the backend validates them and atomically consumes the single-use 2-minute handoff. The backend returns the access token only in the HTTPS response body. The resulting opaque authenticated session expires after 30 days, is not a Steam API key, and is stored in Android Keystore-backed encrypted storage. No authentication credential appears in a URL.
6. App requests the accessible library.

### Review a game
1. User selects a game.
2. For supported games, the app loads achievement schema and player state.
3. App displays completion summary.
4. User selects an achievement.
5. App displays guide, source references, spoiler warning, and verification date.

### Steam synchronization
1. App opens and requests an app-open sync when connected.
2. The backend refreshes and persists the accessible Library snapshot, then synchronizes active supported pilot games within the budget.
3. The response includes the latest successful Library snapshot ID. The app fetches that persisted snapshot with `GET /api/v1/library`, verifies the ID, updates Room, and displays its timestamp/stale state. The GET does not trigger a Steam request.
4. Adding or reactivating a supported game requests that game's sync; pull-to-refresh requests only the selected game.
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
- Pending account-deletion recovery runs in the backend process using the approved recovery policy: startup scan, 30-second polling, stored retry eligibility, leases, and idempotent cleanup. Expired guide-operation-history purges also run in the backend process. No external queue or scheduler is required.
- Tests: Android unit/UI tests where practical; backend pytest and API contract tests.

### Android module proposal
Keep the MVP in `:app`, with package-level UI, domain, and data boundaries. Split Gradle modules only when code ownership, build performance, or dependency isolation demonstrates a need.

The Android Dark Neon design system uses Material 3, remains within `:app`, and preserves MVVM with manual dependency wiring. Its accepted token structure, Preferences DataStore theme preference, foundational component APIs, accessibility targets, previews, and implementation sequence are defined in [ADR-008](docs/decisions/ADR-008-android-design-system.md). Palette values remain provisional pending contrast review; T09 permits subtle gradients and controlled glow subject to validation.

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

**TrackedGame:** one supported membership per account/game, with independent journey state and display order. See T01. The transition contract remains open.

**T04 — Completion milestones.** Record one milestone per account, game and distinct achievement set, only on complete verified Steam evidence of 100%. Compare achievement identifiers, not counts. Repeated syncs cannot duplicate a milestone. Record when the app verified it. Never fabricate a historical completion date. Keep history separate from the current base-game plus DLC percentage, including known unowned DLC. Incomplete evidence leaves the current percentage unknown. Preserve milestones through pause, archive and removal. Delete them with the account. A Trophy Room is not required for the MVP. M42-05 selects a deterministic hash of sorted achievement identifiers. Specify canonical encoding, algorithm and storage before sync and history.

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

**Approved Phase 1A account-deletion persistence design:** The SQLite tables, columns, CHECK constraints, foreign keys/cascades, indexes, state transitions, leases, and atomic cleanup lifecycle are defined in the [Phase 1A technical readiness proposal](docs/phase1a-technical-readiness-proposal.md) and ADR-006. M2 implements the catalog (`0001_initial.sql`) and authentication (`0002_auth_persistence.sql`) migrations; M3 adds `0003_account_deletion.sql`, a durable deletion worker and local monitoring under Decisions 49–52. `deletion_worker_health` is optional when an equivalent process heartbeat exists.

## 8. Initial API contract proposal

Illustrative routes, subject to review:
- `POST /api/v1/auth/steam/login` — creates a mock login attempt and returns an HTTPS mock authorization URL and a non-authorizing attempt reference.
- D61 — `GET /api/v1/auth/mock/authorize` validates the anonymous reference and presents the backend chooser. A same-origin form POST to that path binds either `fixture-user-001` or `fixture-user-002` and creates the handoff. The 302 callback contains only the non-authorizing attempt reference. See [ADR-005](docs/decisions/ADR-005-api-contract.md).
- `POST /api/v1/auth/steam/exchange` — submits `attempt_id` and the PKCE verifier over verified HTTPS; validates the attempt and consumes the single-use handoff to return the 30-day app session.
- `POST /api/v1/auth/logout`
- `DELETE /api/v1/account` — immediately disable the account and revoke all sessions; stop further processing; synchronously delete account/authentication records and all user-specific records required for immediate deletion, including `manual_achievement_state`, `guide_step_progress`, detailed operation history, minimal idempotency records, and server-side pending guide-progress operations before a successful response. If mandatory deletion fails, durably persist a pending deletion operation before returning `503` with `error.code: "deletion_incomplete"`. Keep the account disabled, reject account-scoped operations, automatically retry idempotently, including after restarts, and monitor failures, pending-operation age, and repeated failures; remove the pending operation when mandatory cleanup completes. Never report success until mandatory cleanup completes. A `202` may represent remaining Steam-derived cleanup only and only after mandatory cleanup succeeds; complete it within 30 days. After successful deletion, retain no authentication tombstone, revoked-session hash, or other identifying authentication record. Unknown, expired, or revoked tokens return `401 invalid_session`; Android treats this as invalid authentication, not proof of account deletion. No external queue, new infrastructure, or additional dependency is authorized.
- If the initial account-deletion transaction cannot commit, return HTTP `503 Service Unavailable` with this response and make no partial state change or deletion attempt:

  ```json
  {
    "error": {
      "code": "deletion_not_started",
      "message": "Account deletion could not be started. Please try again."
    }
  }
  ```

  A client may safely retry. If commit outcome is uncertain, reconcile against persisted state first and reuse any existing pending operation; do not create a duplicate operation. If the backend cannot reconcile whether the initial transaction committed, return HTTP `503 Service Unavailable` with:

  ```json
  {
    "error": {
      "code": "deletion_status_unknown",
      "message": "Account deletion status could not be confirmed. Please try again later."
    }
  }
  ```

  Do not start another deletion operation, run cleanup without confirming the durable operation exists, or claim deletion started/completed while the state is unknown. This differs from `deletion_not_started` (confirmed rollback) and `deletion_incomplete` (deletion durably started but mandatory cleanup failed).

  For initial-transaction reconciliation, `active` with no pending operation means the transaction did not start successfully and a new deletion attempt may be considered. `deleting` with a pending operation means the transaction committed; reuse that operation and resume its durable lifecycle. `deleting` without a pending operation is the Decision 24 inconsistent state; apply Decision 25's fail-closed behavior and existing generic server-error handling, without recreating the operation or running cleanup. Do not map this known state to `deletion_status_unknown` or add a deletion-specific HTTP status or error code. Account and operation both absent means deletion is complete. Use `deletion_status_unknown` only when persisted state cannot be reliably determined.

  If the final transaction removing the account and pending deletion operation cannot be reconciled, return HTTP `503 Service Unavailable` with:

  ```json
  {
    "error": {
      "code": "deletion_finalization_unknown",
      "message": "Account deletion completion could not be confirmed. Please try again later."
    }
  }
  ```

  Reconcile persisted state before retrying. Account absent with no operation means deletion is complete. A `deleting` account with its operation resumes recovery. A `deleting` account without its operation is the Decision 24 inconsistent state: apply Decision 25's fail-closed behavior, preserve its status, never reactivate it or recreate the operation, do not run cleanup, emit a sanitized operational error, and require explicit reconciliation. Use existing generic server-error behavior; Android must not infer deletion, terminate the current session, automatically retry, or initiate another deletion request. An `active` account without an operation is the normal state, not the Decision 24 inconsistency; a new deletion request may start the initial atomic transaction. If persisted state cannot be reliably determined, return the existing `503 deletion_finalization_unknown`. Never report success without confirmation. This final-transaction contract is distinct from initial-transaction `503 deletion_status_unknown`.

  **Approved recovery policy:** After synchronous mandatory cleanup fails, use Equal Jitter from the very first retry: the initial exponential backoff interval is 30 seconds, and the actual delay is randomly selected between 50% and 100% of that interval (15–30 seconds for the first retry). Double the interval after each failure, cap it at one hour, and retry indefinitely until mandatory deletion completes. Scan for due pending operations at backend startup and poll every 30 seconds without bypassing a stored future retry time. Workers claim an operation with a five-minute lease and renew it every minute. An expired lease makes the operation reclaimable after a worker crash; cleanup must be idempotent and a stale worker must not finalize work after losing its claim. Recovery never reactivates an account. On successful mandatory deletion, remove the pending operation and all remaining account/authentication identifiers; retain no authentication tombstones, revoked-session hashes, or other identifying authentication records.

  **Approved monitoring:** Use structured backend logs, metrics, and worker heartbeat. Warning: pending deletion older than 15 minutes; at least 3 consecutive cleanup failures; due operation unclaimed for more than 60 seconds after becoming eligible; or expired lease unrecovered for more than 60 seconds. Page: pending deletion older than 1 hour; at least 5 consecutive cleanup failures; no worker poll/heartbeat for more than 2 minutes; due operation unclaimed for more than 5 minutes after becoming eligible; or the same operation has at least 2 lease expirations within 15 minutes. Measure due-operation delay from its retry-eligibility timestamp (`next_attempt_at_ms` or `lease_expires_at_ms`). Never log tokens, Steam IDs, token hashes, account identifiers, or sensitive raw exception data. External alert delivery may be selected later; no provider, integration, queue, service, or new dependency is authorized.
- `GET /api/v1/me`
- `GET /api/v1/library?snapshot_id=<optional>&cursor=<optional>&limit=<optional>` — latest persisted complete accessible Library snapshot with explicit per-game support/stale status and `snapshot_id`; never calls Steam.
- `GET /api/v1/me/tracked-games`, `PUT`/`DELETE /api/v1/me/tracked-games/{app_id}`, and `PUT /api/v1/me/tracked-games/order` — separate supported owned-game tracking membership and display order.
- `GET /api/v1/games` — public, fixture-backed pilot catalog.
- `GET /api/v1/games/{app_id}`
- `GET /api/v1/games/{app_id}/achievements/catalog` — public fixture-backed achievement definitions only; does not include player progress.
- `GET /api/v1/games/{app_id}/achievements` — authenticated `steam_achievement_state` and `manual_achievement_state` read.
- `GET /api/v1/games/{app_id}/guides` — public guide summaries for supported games; unsupported games return `404 game_not_supported`.
- `GET /api/v1/achievements/{app_id}/{api_name}/guide?version=<optional>` — authenticated detail response combines guide content and canonical current-user step progress for the selected/current guide version.
- `POST /api/v1/sync` — synchronous app-open, supported tracking-added (reactivation encoding pending), or single supported tracked-game refresh; no background trigger. Persist an app-open Library snapshot and return its ID with separate Library/game item outcomes and a global run status. The Android client fetches the snapshot using `GET /library`.
- `GET /api/v1/sync/status/{run_id}`
- `PUT`/`DELETE /api/v1/me/games/{app_id}/achievements/{api_name}/manual` — create/update or clear the user's `manual_achievement_state`.
- `PUT /api/v1/me/guides/{guide_id}/versions/{guide_version}/steps/{step_id}/progress` — idempotent server-authoritative `guide_step_progress` with server-receipt-time LWW and sequence tie-breaker; offline clients retain operations locally until acknowledged.
- Sync does not enqueue a background Steam job in the MVP. Offline guide-progress delivery is independent and never triggers Steam calls.

The `POST /api/v1/auth/steam/exchange` response identifies its authentication provider. In Phase 1 mock mode, it must use this response:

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

`mock_subject` identifies only the synthetic fixture identity. Never fabricate or derive a SteamID64 for a mock identity, and never present a mock identity as a real Steam account. A future real Steam provider may return `identity_source: "steam"` with a genuine decimal SteamID64 only after separate human approval.

Use a reference-based callback: `platinumtracker://auth/callback?attempt_id=<non-authorizing-attempt-reference>` or a bare callback. URLs must never contain authorization codes, handoff credentials, PKCE verifiers, bearer tokens, or other authentication credentials. Android sends `attempt_id` and the PKCE verifier to the backend over verified HTTPS. The backend validates the attempt and verifier, atomically consumes the single-use handoff, and returns the access token only in the HTTPS response body.

Login attempts are valid for 10 minutes from creation. The backend stores SHA-256 state hashes and PKCE challenges, never PKCE verifiers. Expired attempt records are retained for 24 hours after expiry, then purged; retention does not extend validity. Under Decision 29, retained-expired, unknown, and purged attempts all use the same HTTP `410 Gone` contract below. Do not reveal whether an attempt existed or was purged, introduce another error code, or use HTTP `401 invalid_session` for an attempt error. Android abandons the current attempt and starts a new one; it does not clear an existing authenticated session because of this response. Periodic cleanup removes consumed or expired handoff records.

```json
{
  "error": {
    "code": "login_attempt_expired",
    "message": "The authentication attempt has expired. Please start again."
  }
}
```

Expired attempts cannot be reused. Android abandons the attempt and requires a new authentication attempt. Server-side expiry is authoritative; client-side timers are informational. Decision 29 applies the same `410 login_attempt_expired` response to unknown and purged attempts, without revealing attempt existence. Android must not clear an existing authenticated session because of this response. This attempt error is distinct from HTTP `401 invalid_session`, which applies to unknown, expired, or revoked authenticated session tokens. Handoffs expire two minutes after creation and are single-use; consumed or expired handoff records are removed through periodic cleanup. Authenticated sessions expire after 30 days.

Use pagination where appropriate, consistent error responses, and API versioning.
Keep public guide/catalog reads distinct from authenticated user library/progress routes. Enforce ownership for all user-specific reads and writes.
The concise JSON request/response defaults are recorded in [ADR-005](docs/decisions/ADR-005-api-contract.md); callback security is recorded in [ADR-003](docs/decisions/ADR-003-auth-session.md).

Achievement-state reads and `manual_achievement_state` mutations require an owned supported App ID; unsupported games do not expose achievement state or manual achievement tracking.

The initial catalog contract returns only the four pilot entries in documented order and marks the response `data_source: "fixture"`. It does not imply Steam API availability, user ownership, playtime, or artwork; unavailable artwork and metadata timestamps are `null` until permitted data is established.

## 9. Security, privacy, reliability

- Steam Web API key is backend-only and supplied through environment variables/secrets.
- Never commit credentials, session secrets, or private user data.
- Never request or store Steam passwords.
- Validate OpenID responses and callback parameters server-side. This requirement does not authorize live Steam/OpenID requests or external-account connections; real Steam/OpenID integration requires separate explicit approval.
- Authentication session exchange must use HTTPS in every environment, including local development. Local development requires a trusted development certificate and appropriate certificate-trust configuration in the Android development environment; no HTTP exception or insecure fallback is permitted. Production certificate and hosting configuration remain separate deployment concerns and are not authorized by this decision. Steam API calls must also use HTTPS.
- The session token is opaque, expires after 30 days, and is stored in Android Keystore-backed encrypted storage; only its hash is stored server-side. Successful server logout revokes only the current application session. The MVP has no refresh flow and no separate account or Steam disconnect operation. Session expiration does not trigger account deletion.

**M42-07.** Warn about pending changes at logout. Revoke only the current session when possible, clear the local token and reconstructible personal cache, and keep preferences and protected pending operations. Offline logout does not confirm remote revocation. Never replay pending changes under a different UUID, even after recreation with the same SteamID. Prefer complete mandatory deletion with no residual work. Do not treat logout, invalidation, confirmed deletion, incomplete deletion or uncertain commits as equivalent.
- Approved Phase 1A local HTTPS architecture: each developer uses an individual local CA; the backend certificate includes `10.0.2.2` as an IP SAN; Uvicorn provides native TLS; Android app trust is configured only in the debug build; hostname/IP verification remains enabled; and cleartext traffic is disabled completely. The production URL, certificates, and hosting remain separate deployment decisions.
- The approved Windows development certificate workflow uses mkcert installed via Chocolatey. Each developer runs `mkcert -install`, issues a backend leaf certificate for `10.0.2.2`, copies only the public CA certificate to an ignored Android debug resource, and uses debug-only Network Security Configuration. Uvicorn serves the certificate with native TLS; renew leaf certificates with the same CA. See [the local HTTPS development guide](docs/local-https-development.md) for setup commands, emulator trust, renewal, and key-handling details.
- Minimize personal data and explain Steam privacy limitations. Document stored data, retention, and storage country before collection.
- Retrieve Steam data only through the approved synchronization triggers: app opening, adding or reactivating a supported game in Tracking, or explicitly requesting a per-game refresh. Do not make Steam requests through any other trigger. Steam synchronization is limited to these triggers; no periodic or automatic background Steam requests are permitted.
- On account deletion, stop processing and delete `steam_achievement_state`, `manual_achievement_state`, `guide_step_progress`, detailed operation history, idempotency records, and server-side pending guide-progress operations before reporting successful deletion. These records must be deleted without retention or anonymization.
- `DELETE /api/v1/account` must disable the account and revoke all sessions before stopping further processing. It must delete the account, authentication records, and all user-specific records required for immediate deletion, including `steam_achievement_state`, `manual_achievement_state`, `guide_step_progress`, detailed operation history, idempotency records, and server-side pending guide-progress operations. Do not retain authentication tombstones, revoked-session hashes, or other identifying authentication records after successful deletion.
- If mandatory deletion fails, durably persist a pending deletion operation before returning `503 deletion_incomplete`. Keep the account disabled, reject account-scoped operations, and retry the deletion idempotently, including after server restarts. Do not reactivate the account or report successful deletion until mandatory cleanup is complete. Monitor failed attempts, pending-operation age, and repeated failures; remove the pending operation when mandatory cleanup completes.
- Return `204 No Content` only when mandatory deletion is complete and no residual Steam-derived cleanup remains. A `202 Accepted` response (`deletion_pending`) is permitted only after mandatory deletion has completed successfully, including deletion of the account, authentication records, and all required user-specific data. The account must no longer exist, and no identifying authentication records or tombstones may remain. Only residual Steam-derived data may remain pending. Track this work through a separate residual-cleanup recovery record, distinct from the account-deletion operation. This record must contain no account or authentication identifiers and must be limited exclusively to completing residual Steam-derived cleanup. Retry pending work at backend startup and hourly while running. All residual Steam-derived cleanup must complete within 30 days, represented by `deletion_due_by`. Retries must use only this separate recovery record and must never recreate, retain, or depend on the account-deletion operation or account/authentication identifiers. The exact non-identifying correlation and cleanup mechanism requires a separate explicit decision and approval before implementation.
- Unknown, expired, or revoked tokens return `401 invalid_session`. Android ends the local session without inferring deletion and suspends pending operations until validated reauthentication to the same original account (T06).
- Retain minimal non-identifying operational logs for 30 days.
- Run Android and backend locally for development, use SQLite and mocked Steam responses by default, and keep local secrets in an ignored environment file. Do not provision cloud services for the MVP.
- Add timeouts, at most one transient retry with backoff per Steam call, caching, and rate limits.
- Enforce per-user authorization on all user-specific endpoints.
- Do not log secrets or unnecessary personal data.
- No external queue, new infrastructure, or additional dependency is authorized.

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
| Large tracked-game sets may exceed one run's budget | Bounded app-open sweep, never-synchronized games first followed by oldest attempt and then Tracking order, explicit not-processed outcomes, and retries only on a later app open or explicit refresh |
| OpenID does not grant private-data access | Explain the privacy boundary; represent unavailable data distinctly |
| User-entered achievement annotations can differ from Steam observations | Keep `manual_achievement_state` separate from `steam_achievement_state` and `guide_step_progress` |
| Steam data handling creates privacy obligations | Minimize stored data, stop processing on account deletion, delete user-specific state immediately and remaining Steam-derived data within 30 days, and publish storage/retention details |

## 11. MVP acceptance criteria
1. Authentication is required before first launch access to any application functionality; no guest mode is supported. Phase 1 uses mocked authentication only. Real Steam/OpenID integration requires separate explicit approval.
2. App displays accessible Steam library.
3. Supported game displays achievement definitions and user unlock state when available.
4. Completion totals are correct when complete supported-game schema and player state are available; otherwise progress is explicitly unknown.
5. Curated guide claims link to evidence and display attribution, named reviewer, and verification date; reused material has documented rights clearance.
6. Missing guides are represented honestly.
7. App-open, Tracking-add/reactivation, and per-game manual triggers follow revised ADR-004/005; there is no periodic or automatic background Steam sync. Runs respect the 15-minute per-user cooldown, one manual bypass per user still consumed in the restarted window, and 30-second overall budget.
8. User sees last-sync status and can manually sync.
9. Backend secrets are absent from Android app and repository.
10. Automated tests cover mapping, sync, and authorization.
11. The complete accessible Library is distinct from the Tracking List; only a supported owned game may be tracked. Unsupported games display `Not yet supported`, cannot synchronize achievements or access achievement guides, and achievement sync dispatches only for tracked supported pilot games.
12. `DELETE /api/v1/account` atomically disables access, revokes all active sessions, and creates the unique pending deletion operation. A confirmed initial transaction failure returns `503 deletion_not_started` with no partial changes or cleanup; an indeterminate initial commit returns `503 deletion_status_unknown`; mandatory cleanup failure after durable start returns `503 deletion_incomplete`; an indeterminate final deletion commit returns `503 deletion_finalization_unknown`. Each contract has its specified response body and distinct semantics. `active` with no operation is normal and a new request may start; `deleting` with an operation resumes recovery; `deleting` without an operation is inconsistent and requires Decision 25's fail-closed handling, existing generic server-error behavior, and explicit reconciliation, with no reactivation, operation recreation, cleanup, or success response; absent account and operation means completed. An indeterminate persisted state uses the uncertainty contract for that transaction phase. Android handles this inconsistent-state response generically and must not treat the account as deleted, terminate the session, automatically retry, or initiate another deletion request. No fifth deletion-specific error contract is introduced. Keep the account disabled and reject account-scoped operations. Apply Equal Jitter from the first retry (30-second initial interval; actual first delay 15–30 seconds), startup scan, 30-second polling, five-minute leases renewed every minute, and idempotent recovery across restarts. Use the approved Warning/Page thresholds and privacy-safe structured logs, metrics, and heartbeat. Remove all user-owned rows and the pending operation atomically after mandatory cleanup; never retain a deleted account state, tombstone, or identifying authentication record. A `202 Accepted` response with `status: "deletion_pending"` and `deletion_due_by` is permitted only after mandatory deletion is complete and no account or identifying authentication records remain. Only residual Steam-derived cleanup may remain. Track it through a separate recovery record, distinct from the account-deletion operation, containing no account/authentication identifiers and limited exclusively to completing that residual cleanup. Retry at backend startup and hourly while running, and complete all residual cleanup within 30 days. Retries must use only this separate record and must never recreate, retain, or depend on the account-deletion operation or account/authentication identifiers. The exact non-identifying correlation and cleanup mechanism requires separate explicit approval before implementation. Unknown, expired, or revoked tokens return `401 invalid_session`; Android ends the local session without inferring deletion and suspends pending operations until validated reauthentication to the same original account (T06). No external queue, service, or dependency is authorized.
13. Achievement reads expose `steam_achievement_state` and `manual_achievement_state` separately; both remain independent from `guide_step_progress`. Unavailable/incomplete Steam data remains unknown. Steam synchronization never overwrites `manual_achievement_state` or `guide_step_progress`.
14. App-open sync refreshes/persists the accessible Library then active supported pilot games; Tracking-add/reactivation and manual refresh request exactly one supported tracked game. Unsupported/untracked games are not sent to Steam achievement calls. The client fetches the returned Library snapshot ID through a GET that makes no provider request.
15. Per-user locking permits at most one active sync. Global sync outcomes are `completed`, `partially_completed`, or `failed`; individual Library/game items are `success`, `failed`, `timed_out`, or `not_processed`. Repeating an idempotency key and payload replays the same run/result; key reuse with a different payload and conflicting in-flight requests return documented conflicts without starting duplicate work.
16. An authenticated guide detail response returns its content and canonical per-step progress for the selected version; a new device can reconstruct progress from that response without operation history.
17. `guide_step_progress` operations use per-user IDs bound to the complete request identity, server-receipt LWW with a monotonic sequence tie-breaker, and canonical responses. Detailed history expires after 90 days; a separate minimal idempotency record is retained for the account lifetime. Same-payload retries return the original result even after history expiry; ID reuse with a different request returns `409 Conflict`. Account deletion immediately removes `manual_achievement_state`, `steam_achievement_state`, `guide_step_progress`, history, idempotency records, and pending guide-progress operations. These user-specific records must not remain pending for the residual cleanup period. Only residual Steam-derived data outside the mandatory user-data deletion may remain for up to 30 days, governed by ADR-005 and ADR-007 and tracked through the separate residual-cleanup recovery record.

18. Verify the fifth-slot race across devices, archive eligibility after new DLC lowers current completion, rejection without verified history, state-independent completion, non-destructive removal and milestone deduplication by identifier set. Test T06 suspension separately from deletion cleanup. Test T07 fallback order, reversible T08 redaction and T09 contrast in both themes.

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
- **Owner-stated direction:** requirements directly stated in the new product brief. Except for approved T01–T09, where these add to or conflict with the current baseline, they are recorded as direction but are not treated as an approved MVP or architecture change.
- **Proposal or future possibility:** ideas explicitly described as possible, future, or undecided. Discussion is not approval.
- **Unresolved:** a decision that needs clarification or explicit approval before it can guide implementation.

M4.1.2 amends ADR-001 through ADR-008 for the approved T01–T09 decisions. Earlier provisions remain in force unless explicitly superseded. These revisions do not authorize API-key creation, external-account connection, live Steam/OpenID requests, new production dependencies, external services, or guide-source collection.

### 14.2 Owner-stated product requirements

#### Account, library, and tracking

- The approved first-use flow is welcome, mandatory authentication (no guest mode), import of the complete accessible Steam library, selection of games to track, and dashboard. No application functionality is available before authentication. Phase 1 uses a mock identity only; do not make a live Steam/OpenID request without separate explicit approval. Never ask for or store Steam passwords.
- Use backend-validated Steam OpenID. OpenID authenticates identity but does not grant access to private Steam data.
- Treat the **Library** (the complete accessible set of games Steam reports as owned) and **Tracking List** (games the player intends to complete) as separate concepts. Only supported owned games may be tracked. Unsupported entries display `Not yet supported` and cannot synchronize achievements or access achievement guides. Adding, removing, reordering and changing state require connectivity. Activation requires a supported owned game and a free slot under T01. Automatic sorting by criteria such as progress, recent activity, or completion percentage is desired. A 100%-complete game remains tracked until the user removes it. A game with no Steam achievements must not show an achievement completion percentage or achievement-specific statistics. General progression guides for non-pilot games are a future, unapproved idea; unsupported games have no guide access in the MVP.
- T08 recommends next steps within a journey. Broader game discovery remains deferred.

#### Achievement state and synchronization

- `steam_achievement_state` is authoritative for official achievements. Keep it separate from `manual_achievement_state` and `guide_step_progress`. Neither `manual_achievement_state` nor `guide_step_progress` changes `steam_achievement_state`. When Steam confirms a newly unlocked achievement, the application may offer the user the option to mark its associated guide steps as completed. This behavior is a proposed product feature and is not part of the approved MVP baseline. It requires an explicit product decision before implementation.
- Present locked/unlocked state only when supported by a complete, successful Steam result. Preserve the last known state offline and when Steam is unavailable; show its last-sync time and make possible staleness clear. Represent successful, partial, failed, unavailable, and timed-out outcomes explicitly.
- T02 in §3 and ADR-004/005 governs Steam eligibility, snapshots, in-flight work and cooldowns. No periodic or background synchronization.

#### Achievement browsing and guide use

- Default to one achievement list with name search. Add categories only where reliable, relevant source data supports them; do not invent categories. Advanced achievement filters are not wanted initially.
- The approved completion percentage counts all game achievements, including DLC achievements and DLCs the user may not own. Preserve base-game versus DLC origin when available. When new DLC achievements appear, update the total and recalculate progress; a previously complete game may consequently fall below 100%. A future version may add separate base-game/DLC percentages and a DLC tab. Steam schema coverage and the interpretation of DLC ownership remain subject to source validation.
- Achievement information may grow to include guide availability/generation status, difficulty, global Steam rarity, rarity relative to the same game, prerequisites, and warnings. Difficulty and rarity are different. A 1–5 difficulty rating may be supported by skill, time, RNG, missables, complexity, and multiplayer dimensions. A global game-completion score such as 1–10 is only a future possibility.
- Guides are shared globally, not personalized/generated separately for each user. A guide may include a short summary, difficulty/rarity, prerequisites, warnings and spoiler cues, interactive steps, expandable details, relevant media/resources, and source references. Sections are conditional; not every guide needs all of them.
- Save step completion automatically and let users update multiple steps later. Normal guide mode retains full detail. A simplified optional Game Mode should foreground the current step and provide quick navigation/progress controls. T08 governs spoiler disclosure.
- A separate, flexible per-game progression guide is desired in the broader product direction. It may group stages, parallel objectives, dependencies only where required, missable warnings, related achievements, and links to achievement guides. Give it a separate game-page entry point and avoid forcing users who want one achievement to use it. Its MVP timing is unresolved.
Use rules and verified editorial dependencies to suggest next steps from missing achievements, prerequisites, missables, guide steps, parallel objectives and editorial priorities. Keep navigation free. Use conditional advice where internal game state is unknown.

Editors classify spoilers as `none`, `minor` or `major`. Hide minor and major by default across names, images, descriptions, guides, search and recommendations. Each reveal must be explicit, individual and reversible.

Curate English guides with traceable sources, last review, version, known limitations and a way to report problems. Keep factual review, rights clearance and community validation distinct. AI may assist internal editors only. No automatic publishing, production AI, live game monitoring or advanced route optimization in the MVP.

#### Guide research, generation, feedback, and maintenance

The generation and community proposals below are outside the MVP. T08 allows AI assistance only inside the editorial workflow and requires independent factual and rights review.

- The proposed AI-assisted workflow researches multiple candidate sources, evaluates reliability, compares claims, surfaces contradictions, and marks uncertainty rather than inventing answers. Output must be original summaries, not copied content; retain source links, claim-level provenance, and evidence of rights/licensing. Reuse existing guides, reviewed knowledge, and cached research where suitable. Popular games may be prepared in advance; otherwise generate a missing guide on demand.
- Cost is a major objective: prefer free/open-source models where practical, consider self-hosting only with its real operating costs accounted for, generate only when needed, avoid unnecessary regeneration, and reuse each generated guide globally. Generation may take minutes or wait in a queue. A failed job can be retried; duplicate jobs for the same achievement should be avoided. The intended priority is achievements not yet unlocked by users, then rarity and difficulty, then collective demand, and arrival order as a tie-breaker. Add a fairness mechanism so high-demand games cannot monopolize the queue.
- Enqueue guide generation when a user opens a guide-less achievement, let the user continue browsing, and show queued, processing, completed, or failed status. Do not enqueue duplicate jobs. Prioritize achievements not yet unlocked by users, then rarity and difficulty, then collective demand, and arrival order as a tie-breaker. Do not compromise quality for speed. Publish only supported steps; if evidence is insufficient, mark the guide `Incomplete`, and do not publish an empty guide. These generation and publication details are not part of the current MVP baseline: human review, rights clearance, and the roadmap's curation requirements still apply until explicitly reconciled.
- Guide-step completion is distinct from community validation. A Steam unlock does not prove that the guide was followed. The proposed per-step states are `Not validated`, `Community validated`, and `Under Review`. Each user counts once per step, with equal initial weight. One report creates an alert; multiple independent reports or contradictory evidence can move the step into review. A single user cannot invalidate an established guide. Users may report incorrect steps and suggest improvements, but cannot directly edit validated guides. AI may analyze reports and suggest revisions, but must not automatically approve every suggestion. Preserve guide version history and source provenance.
- Reputation weighting is a future possibility, not an initial requirement. Do not create a complex reputation system or reward contribution volume over quality.
- The proposed maintenance process monitors only selected sources, tracks guide versions/outdated status, and lets users report incorrect/outdated steps. A relevant source change may mark an affected guide `Under Review`; keep its prior version available. Reassess affected steps/guides only. A source change triggers review, not automatic rewriting or publishing; require review and validation before replacement. Access and source terms may make monitoring infeasible; see §14.6.

#### Offline use, storage, and local retention

Automatically cache tracked game content. Give active games highest priority, keep existing paused content at lower priority and retain archived content while space allows. Removed games become eligible for eviction. Cache clearing never removes progress or pending operations.

Offline, show the last cached Library, achievements, guides and history. Allow checking and unchecking guide steps. Flag stale Steam data and isolate accounts. Tracking changes, Steam sync and fetching new guides require connectivity. Version content updates, prioritize text and progress, compress and lazily load images and exclude video downloads. Measure storage before setting limits. Manual guide downloads are deferred.

First authentication requires connectivity. Allow offline access until the local 30-day session expires, then require reauthentication. The backend remains authoritative. Devices cannot immediately detect remote revocation offline.

Persist step changes locally and reflect them immediately in the UI. Retain the account-specific queue across shutdown and transient failures. Deliver automatically only in the foreground on reconnection or online reopen with a validated session. Never initiate Steam sync. Preserve server authority, version isolation, operation identity, replay, conflict resolution and retention.

An invalid session suspends delivery. A `401 invalid_session` ends the local session without proving deletion. Keep pending operations isolated until the same original account reauthenticates. Never deliver through a different identity. Confirmed account deletion clears local account data and pending operations. Preserve the existing `503 deletion_incomplete` rule to clear session and pending operations without claiming success. Other deletion responses retain their distinct handling.
- Users should see total storage, usage by category and game, clear all or per-game cache, and confirm what will be removed. A configurable storage limit remains a proposal. Cache clearing must not remove `manual_achievement_state`, `guide_step_progress`, or personal history. Any configurable storage cap requires measurement first.

#### Cross-device progress, ratings, and achievement celebrations

- The approved source of truth for `guide_step_progress` is the server. Offline operations are retained locally until acknowledged and delivered independently from Steam synchronization. Operation IDs are unique per user and bound to guide, version, step, and completion value. Server receipt timestamps determine Last Write Wins; a monotonic server sequence breaks equal-timestamp ties. Authenticated guide reads return guide content and canonical per-step progress. Detailed operation history is retained 90 days while active; minimal idempotency records remain for the account lifetime and preserve exact replay results after history expiry. Account deletion removes `manual_achievement_state`, `guide_step_progress`, and both operation-record classes. On `401 invalid_session`, Android ends the local session without inferring deletion and suspends pending operations until validated reauthentication to the same original account (T06). This applies only to guide-step progress operations, never `steam_achievement_state`.
- Achievement rarity is based on Steam's global unlock percentage. Overall game-completion difficulty is requested as a hybrid 1–10 model: an AI estimate and community ratings contribute to the final rating and must be clearly distinguished. Users may submit one active rating per game and update it; optionally they rate skill, time, RNG, missables, multiplayer, and complexity. Anyone may rate, but a rating by a user with every achievement unlocked (confirmed by Steam) carries more weight. Do not present community ratings as representative until sufficient data exists. The rating threshold, aggregation formula, AI provenance, and data availability remain open.
- When a sync first detects newly unlocked achievements, show an in-app notification and a small celebration on the game page. Celebrate rare unlocks individually, group common unlocks, and do not repeat celebrations on later syncs. No push notification is requested for the MVP; the rarity threshold and presentation details remain unresolved.

#### Dashboard, profile, and settings

Use Home, Library, Tracking and Profile. Open Game Detail on Journey, alongside Achievements and Overview. Store Dark/Light/System, pinned game, last viewed game, revealed spoilers, onboarding completion and celebration reduction or disabling locally per account in Preferences DataStore. No cross-device preference sync in the MVP. Reinstallation may reset preferences.

Home selects the active pin, then the last active game viewed, then the most recently added active game, then a prompt to start a journey. Pausing or archiving temporarily skips the pin. Resuming restores it. Removing the game from Tracking clears the pin.

Guides remain accessible through games and achievements. No separate primary guide destination is planned.
- Settings should be one page with grouped Appearance, Account, Synchronization, Guides/spoilers, Storage, About/licenses, and Support options.
#### Recognition, cosmetics, completion, onboarding and visual direction

P17 supersedes the global XP proposal. Personal distinctions without XP or artificial streaks remain post-MVP.

- Cosmetic rewards may be earned through progression and must remain purely visual. The application is intended to remain free, with all essential functionality free. Optional paid cosmetics and voluntary support (including donations or optional recurring support) are possible revenue sources, not approved implementation scope. Avoid aggressive monetization or constant payment prompts. Advertising has not been approved.
- At 100% completion, a brief, dismissible, non-intrusive celebration may show game/artwork, completion and achievement/rarity counts, completion time if available and a cosmetic reward if applicable. Retain the summary in profile history.
- Keep optional onboarding short and contextual: do not require all preferences up front; explain advanced features when first used.
- Provide both traditional guide mode (full list, expandable steps, checkboxes) and Game Mode (current-step focus, quick navigation, simple controls, fewer distractions). Both modes share the same progress.
Evolve Dark Neon and Material 3 toward cinematic Premium Gaming. Use curated global and game tokens with global fallback in Dark/Light/System. Indicative pairs are purple/silver globally, red/gold for Hades, cyan/orange for Portal 2, green/gold for Stardew Valley and purple/green for Terraria.

Adapt primary buttons, progress, selected tabs and subtle backgrounds or surfaces. Keep navigation, typography, component structure and semantic colors consistent. Reuse Compose and Material 3 components. No new Gradle module or external library solely for this system.

Allow subtle gradients, controlled glow, imagery with readable overlays, microanimations and proportionate celebrations. Avoid permanent animated backgrounds, constant particles and costly effects. Respect reduced motion, accessibility, contrast and image rights. Final colors, fonts, layouts and animation details require prototyping and validation.
- Do not commit to push notifications in the MVP. How guide-generation notifications should work is undecided. Game discovery, social features, global platinum difficulty, reputation weighting, and expanded cosmetics remain future possibilities.

### 14.3 MVP, candidate scope, and future possibilities

| Classification | Scope |
|---|---|
| **Approved MVP baseline** | Android and Steam only; mandatory authentication from first launch with no guest mode; no application functionality before an authenticated session; Phase 1 mocked authentication only; complete accessible Library; achievement/achievement-guide support limited to the four pilots; only supported owned games may be tracked under T01; unsupported games display `Not yet supported` and cannot sync achievements or access achievement guides; mocked provider/OpenID behavior during Phase 1; curated, English, structured guides with traceable sources and separate factual/rights review; independent `steam_achievement_state`, `manual_achievement_state`, and `guide_step_progress`; T02 app-open active selection, addition/reactivation and any-state manual refresh; no periodic/scheduled background Steam sync; 30-second budget, bounded retries, cooldown, locking and idempotency; server-authoritative guide_step_progress with receipt-time LWW, sequence tie-breaker, cross-device reads, 90-day detailed operation history, account-lifetime minimal idempotency records, and account-deletion cleanup. Offline operation delivery must remain independent from Steam synchronization; its foreground queue design and dependencies require explicit approval. |
| **Owner-stated direction still requiring scope reconciliation** | Expanded guide-generation/publication workflow; general progression guides; richer Game Mode and profile statistics; AI/community global difficulty; social profiles and monetization; configurable storage management; detailed community moderation and source monitoring. |
| **Future phases / candidates** | AI-assisted on-demand/global guide generation and source monitoring; general progression guides; richer Game Mode and profile statistics; personal distinctions and cosmetic rewards; configurable storage management; detailed community moderation and difficulty aggregation; earned/optional paid cosmetics and voluntary project support. Sequence only after scope, technical, rights, privacy, and cost decisions. |
| **Explicitly deferred / excluded for MVP** | Push notifications; public profiles, friends, and social features; per-game levels; advanced achievement filters; global game-platinum difficulty beyond the proposed community/AI rating system; DLC-specific progress split/tab; advertising; unsupported or speculative guide instructions; unrestricted source scraping or reuse without permission. |
| **Unresolved decisions** | AI guide publication/source-rights/cost gates; rating formulas and minimum sample size; guide-review state mapping; measured capacity, alert thresholds, and ingress controls for account-lifetime idempotency records; measured cache limits; rarity thresholds for celebrations; cosmetic funding details; and generation-completion notification behavior. |

Read this historical register with the approved T01–T09 amendments in §1: the discovery direction is recorded as confirmed product intent, the accepted project/ADR baseline remains the current approved MVP, and future, deferred, and unresolved items are identified separately. Confirmed product intent does not itself revise an accepted ADR or approve implementation scope.

The approved achievement completion denominator includes all known base-game and DLC achievements, including DLC the user may not own. Provider-data coverage and completeness remain subject to validation; incomplete or unavailable data must not be presented as fully reliable achievement coverage or completion percentages.

### 14.4 Conflict report

| New direction | Existing decision or evidence | Required handling |
|---|---|---|
| Steam sign-in is mandatory before first launch access. | The product owner has approved mandatory authentication with no guest mode. The Android application does not yet implement the sign-in flow or mandatory first-launch authentication gate. Backend mock authentication and its required persistence were implemented in M2. Real Steam/OpenID authentication and live integration remain unauthorized and require separate explicit approval. |
| Import the complete accessible Library; sync achievements only for active supported pilots at app open, with targeted requests under T02; no periodic/background Steam sync. | Revised ADR-004/005/007 and `AGENTS.md` define this policy and supersede the previous periodic model. | Implement against the revised ADRs. Offline guide-progress delivery is independent and never authorizes or triggers Steam calls. |
| Automatically enqueue and globally publish AI-generated guides when opened, optionally prebuilding popular games. | Current spec and roadmap require manual curation and permit internal AI assistance only; guides require factual review, claim evidence, and separate rights clearance. ADR-006 requires traceable sources and independent rights/factual status. | Production AI is excluded from the MVP. Resolve human review/publication gates, rights, operational cost, and queue scope before altering the guide workflow. |
| Adaptive themes and effects | T09 revises ADR-008. | Prototype curated palettes and limited effects, then validate accessibility and performance. |
| Make cross-device `guide_step_progress` server-authoritative with server-receipt-time Last Write Wins, unique operation IDs, canonical responses, and operation history. | Revised ADR-005/006/007 define read/write semantics, version isolation, operation identity, 90-day detailed history, account-lifetime minimal idempotency records, and deletion behavior. | Implement `guide_step_progress` separately from `steam_achievement_state` and `manual_achievement_state`. Measure durable idempotency-record growth and establish capacity-based monitoring and ingress controls before deployment; do not expire records while the account exists. |
| Use the DLC-inclusive achievement completion denominator and revise totals when DLC achievements are discovered. | ADR-005 defines the approved denominator as all known base-game and DLC achievements, including DLC the user may not own. The current synthetic fixture contains one sample definition per pilot and no DLC metadata. | Keep the approved denominator rule fixed. Validate Steam schema and player-state coverage; when provider data is incomplete or unavailable, do not imply that achievement coverage or completion percentages are fully reliable. Preserve base/DLC origin when evidence exists. |
| Replace the possible future 1–10 global game difficulty score with an AI estimate plus community rating and Steam-completion-weighted votes. | Existing §3 describes such a global score only as a future possibility; the implementation has no difficulty/rating data. | Record as owner direction for a future phase; decide model provenance, rating aggregation, minimum sample size, bias controls, and user-data policy before publishing scores. |
| Mark affected guides `Under Review` after source changes and keep the previous version. | Existing editorial vocabulary is `draft`, `needs_review`, `verified`, and `deprecated`; ADR-006 requires guide versioning and source provenance. | Preserve version history and review-before-replacement. Decide whether `Under Review` maps to existing `needs_review` or is a distinct state; do not change editorial/API states in this task. |
| Social profiles, distinctions and funding | T11–T12 deferred. | Exclude XP and artificial streaks. Review privacy, rights and costs first. |
| Cache retention | T05 replaces the seven-day proposal. | Evict removed content as needed without losing progress or pending operations. |
| Product spec lists seven ADRs while ADR-008 is accepted. | ADR-008 is accepted and already referenced in §6 and the Android foundation phase of the roadmap, but was omitted from the §12 list and the roadmap's “seven ADRs” wording. | Resolved: §12 lists ADR-001 through ADR-008, and `ROADMAP.md` no longer states a stale ADR count. No ADR changes were needed for this specific finding. |

### 14.5 Current implementation snapshot

M1 local HTTPS and M2 backend authentication are complete. On 2026-12-18 the product owner manually merged [PR #5](https://github.com/Dokas10/PlatinumTracker/pull/5) into `master` at `41b3310`. The [Phase 1A record](docs/phase1a-technical-readiness-proposal.md) indexes Decisions 31–48 and the hosted test evidence. The required `Backend tests and coverage` check passed all 220 tests and three independent coverage thresholds. Copilot review remains unconfirmed.

The repository is an active development project with a fixture-backed application foundation and partially implemented Phase 1A backend capabilities. It is not the complete product described above.

Implemented foundations include:

- Native Android application foundation using Kotlin and Jetpack Compose, integrated with the backend.
- FastAPI backend foundation with SQLite persistence and migrations.
- Fixture-backed game and achievement catalogs for Portal 2 (620), Stardew Valley (413150), Hades (1145360), and Terraria (105600).
- Approved local HTTPS development configuration, including Uvicorn native TLS, developer-specific certificates, and debug-only Android certificate trust.
- Backend mock authentication and its required persistence (M2), including login attempts, single-use authentication handoffs, PKCE validation, session creation, session validation, and logout. Phase 1D adds backend-controlled mock selection (D61) and migration 0004 (D62). Both deletion commits invalidate older anonymous attempts globally and remove only the deleted subject's bound proofs. Other accounts retain sessions and bound attempts. The Android session owner remains the validated UUID. No external authentication is enabled.
- Phase 1C is implemented locally. Android gates navigation on session validation. Debug uses the external browser, encrypted PKCE and mock HTTPS endpoints. Profile displays the validated identity and supports logout and account deletion. Release stays locked without an approved provider. The earlier diagnostic screen is outside the startup flow.
- Backend `main.py` mounts health, public game-catalog, fixture achievement-catalog, and mock authentication routes. `MockSteamProvider` returns synthetic schema/player-state fixtures, not live Steam data.

- M3 implements HTTPS `DELETE /api/v1/account`, immediate session removal, fenced recovery and alerting. M3.7.2 independent QA passed. Local validation passed all 284 tests and the three coverage gates. M3 backend deletion merged into `master` in [PR #8](https://github.com/Dokas10/PlatinumTracker/pull/8) at `4834954`. [Post-merge CI](https://github.com/Dokas10/PlatinumTracker/actions/runs/50429039372) confirmed 284 passes and all coverage gates. See [M3 validation and operational limitations](docs/phase1a-technical-readiness-proposal.md#m3-local-validation). See `backend/tests/test_account_deletion.py`, `test_deletion_repository.py` and `test_deletion_monitor.py`.

The following product capabilities remain unimplemented:

- Real Steam/OpenID authentication and live Steam integration, which remain unauthorized and require separate explicit approval.
- Library import and synchronization, including persistence of the user's Steam Library snapshot.
- Achievement synchronization and persistent `manual_achievement_state`.
- Cross-device `guide_step_progress` persistence and offline delivery.
- Curated guides, AI guide generation, and community reports.
- Full profiles beyond mock account management, personal distinctions, and monetization.

The project has accepted designs and API contracts for some future capabilities, notably authentication, synchronization, API behavior, privacy, provenance, and visual foundations. A documented design, API contract, or fixture is not evidence that a feature is implemented or that external access is approved.

Implementation evidence inspected includes `android/app/src/main/java/com/platinumtracker/app/MainActivity.kt`, `home/ui/HomeScreen.kt`, catalog repositories and ViewModels, `backend/app/main.py`, `backend/app/api/games.py`, `backend/app/api/achievement_catalog.py`, `backend/app/catalog.py`, `backend/app/integrations/steam/mock_provider.py`, `backend/app/api/auth.py`, `backend/app/services/auth.py`, `backend/app/persistence/auth_repository.py`, `backend/app/persistence/migrations/0002_auth_persistence.sql`, `backend/tests/test_auth_api.py`, and `backend/tests/test_database.py`.

### 14.6 Unresolved product and policy questions

1. What should first launch show when library details are private or unavailable?
2. Which remaining proposals, such as general progression guides and Game Mode, warrant separate scope review? Production AI and social distinctions remain outside the MVP.
3. If guide generation is explored, what human review is required before publication, what sources/access methods are permitted, what cost/latency is acceptable, and what controls govern retries and regeneration?
4. What notification experience, if any, should report guide-generation completion? Push is not approved.
5. Who reviews community suggestions/reports, what evidence and thresholds move one step into review, and how are duplicate, abusive, or contradictory reports handled without a reputation system?
6. Which sources permit selective change monitoring, and what rights/terms permit storing or reusing their content? A public URL alone does not establish access or reuse rights.
7. What storage limits do device measurements support? Detailed guide-progress operation history is fixed at 90 days while active; `steam_achievement_state`, `manual_achievement_state`, `guide_step_progress`, history, idempotency records, and pending guide-progress operations are deleted on account deletion.
8. What measured storage budget, alert thresholds, and request-rate controls are appropriate for account-lifetime idempotency records? Set these from measured operation volumes and capacity; never impose an arbitrary record-expiry period that weakens replay guarantees.
9. Can Steam data support base-game/DLC origin and player state for the requested denominator, including DLC the user does not own? What should the UI show when catalog coverage is incomplete?
10. What are AI difficulty provenance, community-rating aggregation/weighting, minimum sample size, Steam completion proof, and treatment of missing/conflicting data? Which source supplies completion time and rarity refreshes?
11. What do `Incomplete` guide completeness and `Under Review` map to in the existing editorial workflow?
12. What privacy, moderation and quality controls would future profiles and distinctions need?
13. Are cosmetic rewards earned, sold, or both? Which payment, legal and operational constraints apply before considering deferred T12 options? Essential functionality remains free. Ads remain unapproved.
14. How will per-item spoiler preferences be isolated and erased locally? What rarity threshold drives individual celebrations, and how are new common unlocks grouped without repeated presentations?

### 14.7 Proposed roadmap adjustment

The approved four-game support boundary, complete accessible Library, supported-only Tracking List, app-open-triggered, addition/reactivation-triggered, and explicitly requested per-game Steam synchronization policy, and server-authoritative guide-progress contract are now the planning baseline in revised ADR-004/005/006/007. Preserve the mocked-only integration gate and curated-guide rights/review requirements. The proposed phases in `ROADMAP.md` remain candidates for the other discovery features; they are not blanket approval to implement AI generation, ratings, monetization, or other unresolved scope. Resolve §14.6 and obtain required approval before expanding those features.

### 14.8 Assumptions and risks

- “Steam is the source of truth” applies to official Steam unlock state only; it does not establish API availability, data completeness, player ownership, guide-step completion, or rights to third-party content.
- A Tracking List is a user intent concept, not a substitute for Steam ownership. Cached/local values must remain visibly distinct from current Steam observations and synthetic fixtures.
- “Free/open-source” does not mean zero hosting, compute, moderation, storage, legal, or maintenance cost. AI generation and selective source monitoring can create material operating and policy risk.
- Evictable content must remain separate from durable pending writes and account progress. Before implementation, specify queue storage, retry scheduling within M42-07 bounds, UUID isolation mechanics, backup exclusions and secure erasure.
- Proposed social/profile, contribution, and recognition features create privacy, abuse, moderation, and incentive risks; no public visibility or reward model is assumed.
- Game imagery, completion times, rarity values, difficulty ratings, and media require a reliable source and appropriate access/use rights. Do not fabricate or imply verification.
