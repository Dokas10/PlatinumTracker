# Platinum Tracker — Roadmap

**Version:** 0.1 | **Status:** Proposed; planning only

## Guiding approach
Deliver a thin vertical slice before expanding. Validate Steam access and achievement data early, then build Android around proven backend contracts. Guide quality and rights clearance are product-critical.

## Phase 0 — Discovery and technical validation
**Goal:** remove the largest unknowns before implementation.
- Review `PROJECT_SPEC.md` with Product, Architecture, Backend, Android, and Research agents.
- Verify current Steam OpenID/Web API requirements, visibility restrictions, and endpoint behavior.
- Confirm what is retrievable for owned games, achievement schemas, and player states.
- Define source policy and permitted guide acquisition workflow.
- Select 3–5 representative Steam games for feasibility checks.
- Finalize API contracts and data model.
- Confirm local workflow and zero-cost constraints.

**Exit:** human-approved architecture decisions; documented Steam endpoint/privacy test plan; source/rights policy; explicit approval to begin Phase 1.

## Phase 1 — Steam integration vertical slice
**Goal:** retrieve one public Steam user's library and achievement data through a small backend.
- Create FastAPI project and configuration.
- Implement Steam OpenID relying-party flow.
- Store SteamID64 and create application session.
- Implement Steam API adapter and typed response mapping.
- Retrieve owned games and one game's schema/player state.
- Add caching, timeout, retry, and rate-limit handling.
- Add backend tests using fixtures/mocks.

**Exit:** local backend retrieves accessible library data; limitations documented; secrets only in local environment configuration.

## Phase 2 — Android foundation and library
**Goal:** display the Steam library in a native app.
- Create Android project/module structure.
- Add navigation, theme, networking, and approved DI approach.
- Implement Steam connect browser flow.
- Implement library list and loading/empty/error/privacy states.
- Cache library data in Room.

**Exit:** user connects and sees accessible library; offline/error handling and tests are in place.

## Phase 3 — Achievement tracker and synchronization
**Goal:** show reliable progress and keep it fresh.
- Implement game details and achievement list.
- Calculate completion counts/percentage.
- Distinguish Steam-confirmed and manual statuses.
- Implement app-open sync with cooldown.
- Implement WorkManager periodic sync with network constraints.
- Add sync status, last successful sync, retry, and manual sync.
- Test duplicate/retried sync and conflict rules.

**Exit:** correct progress for test games; observable best-effort sync; manual status is not silently overwritten.

## Phase 4 — Curated guide system
**Goal:** provide trustworthy step-by-step guidance for selected games.
- Implement guide/source data models.
- Implement guide API and Android guide detail UI.
- Define editorial workflow and review checklist.
- Build source registry and permitted source-specific adapters.
- Curate guides for a small pilot set.
- Add missable, playthrough, difficulty, prerequisite, and spoiler metadata.
- Add source links, attribution, and verification dates.

**Exit:** pilot game has reviewed guides; every guide has traceable sources and editorial status; uncertainty is explicit.

## Phase 5 — Completion experience
**Goal:** help users plan 100% completion.
- Add dashboard, filters, favourites, and remaining-achievement views.
- Add guide availability indicators.
- Add recommended checklist ordering only where supported by verified guide data.
- Add preferences and sync controls.

**Exit:** user can select a game, see what remains, and follow available guides without unsupported completion guarantees.

## Phase 6 — Alpha hardening
**Goal:** prepare a stable private alpha.
- Security/privacy review and backend authorization tests.
- Android accessibility/UI review.
- Database migration and failure-mode tests.
- Rate-limit and battery impact review.
- Setup documentation and human acceptance test.

**Exit:** MVP acceptance criteria met, limitations visible, human approves release candidate.

## Deferred
AI-assisted guide drafting with source-grounded citations and mandatory review; other platforms; user-submitted guides/moderation; completion route planner; community features; optional hosted backend.

## Prioritization
Prefer correctness and traceability over breadth. A small number of accurate, reviewed guides is better than broad but unreliable coverage.
