# Platinum Tracker — Roadmap

**Version:** 0.1 | **Status:** Proposed; planning only

## Guiding approach
Deliver a thin vertical slice before expanding. Start with mocked provider responses; validate Steam access, OpenID behavior, and guide rights before any real external integration. Guide quality and rights clearance are product-critical.

## Phase 0 — Discovery and technical validation
**Goal:** resolve documentation and contract decisions; prepare gated provider validation.
- Review `PROJECT_SPEC.md` with Product, Architecture, Backend, Android, Research, and QA specialists.
- Define the validation procedure for Steam OpenID/Web API behavior, visibility restrictions, endpoint behavior, and guide-source rights. Run checks only at the approved pre-integration gate; do not infer availability or permissions.
- Complete ADR-001 through ADR-007 and finalize API contracts and data states.
- Keep the [pilot validation checklist](docs/phase0-validation-checklist.md) ready for the pre-integration gate. Local callback mechanics can be exercised with mocks and no public host.
- Confirm local workflow, key-registration requirements, privacy disclosures, retention, and zero-cost constraints. Default development uses local Android/backend processes, SQLite, mocked Steam responses, and an ignored local secrets file.

**Exit:** reviewed ADRs, API contract, and validation checklist; human approval to begin mocked-only Phase 1. Empirical API, OpenID, and source-rights checks are not Phase 0 exit requirements; they must pass before real external integration.

## Phase 1 — Mocked vertical slice
**Goal:** build and verify the backend/mobile flow against fixtures without contacting Steam or other guide sources.
- Create FastAPI project and configuration.
- Implement OpenID flow mechanics using mocked callback/assertion fixtures and local callback validation only.
- Add `DELETE /api/v1/account` to disable access, revoke sessions, cancel sync, and complete deletion within 30 days.
- Store SteamID64 and create a 30-day opaque session via a single-use 2-minute handoff; use Android Keystore-backed encrypted storage and revoke at logout/disconnect.
- Implement the provider adapter boundary and typed response mapping against mocked Steam fixtures.
- Exercise accessible, private, unavailable, partial, timeout, and error fixtures for library/schema/player state.
- Preserve private/unavailable/error outcomes distinctly from empty data.
- Add caching, timeout, retry, and rate-limit handling.
- Add backend tests using fixtures/mocks.

**Exit:** mocked end-to-end flows and acceptance criteria pass; no API key, external account, or live request has been used.

## Pre-integration validation and approval gate
Before real external integration, obtain explicit human approval to perform the proposed live validation. Then validate current Steam Web API/OpenID behavior and access limitations, and manually review retrieval/reuse rights for candidate guide sources. Record evidence, inaccessible cases, and permitted use in the pilot checklist. Creating API keys, connecting external accounts, and making live requests each require explicit approval. Do not proceed to real provider integration until validation results and a separate integration approval are recorded.

## Phase 2 — Android foundation and library
**Goal:** display the Steam library in a native app.
- Create the Android app structure; begin in one `:app` module.
- Implement the Material 3 Dark Neon tokens and light/dark/system theme wrapper in `:app`, following [ADR-008](docs/decisions/ADR-008-android-design-system.md).
- Persist the theme mode with Preferences DataStore and wire it through the existing MVVM and manual dependency setup.
- Add and preview foundational feature-neutral Compose components in both themes; review accessibility contrast before migrating feature screens.
- Add navigation and networking; preserve manual dependency wiring and add no DI framework.
- Implement Steam connect browser flow.
- Add background-sync Settings consent, default off; app-open/manual sync remain available when it is off.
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
- Enforce opt-in before scheduling periodic sync; revocation cancels background work without disabling app-open/manual sync.
- Use synchronous sync with a 30-second overall budget, 5-second Steam-call timeout, at most one transient retry, and explicit partial/timeout outcomes.
- Enforce a 15-minute cooldown from each accepted run; allow one explicit Sync Now bypass per user per cooldown window.
- Limit default sync to the four pilot games and explicit single-game requests; enforce per-user in-flight locking and idempotency-key replay behavior.
- Add sync status, last successful sync, retry, and manual sync.
- Test duplicate/retried sync and conflict rules.

**Exit:** correct progress for test games; observable best-effort sync; manual status is not silently overwritten.

## Phase 4 — Curated guide system
**Goal:** provide trustworthy step-by-step guidance for selected games.
- Implement guide/source data models.
- Implement guide API and Android guide detail UI.
- Define editorial workflow and review checklist.
- Build a source registry and only permitted source-specific adapters; manual curation is the default.
- Curate a bounded set for the Phase 0 pilot games, with claim-level evidence and separate rights clearance.
- Add missable, playthrough, difficulty, prerequisite, and spoiler metadata.
- Add source links, attribution, and verification dates.

**Exit:** pilot game has reviewed guides; every guide has traceable sources and editorial status; uncertainty is explicit.

## Phase 5 — Completion experience
**Goal:** help users plan 100% completion.
- Add a core remaining-achievement view and simple library filters; defer favourites and dashboard polish beyond MVP.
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

## Human approvals still required
- The seven ADRs and MVP defaults are approved; confirm any changes to them before implementation.
- No callback pattern remains undecided: custom URL scheme with state and S256 verifier is the MVP default in ADR-003. Final route/field naming may be confirmed during implementation planning.
- Confirm the four pilot candidates after Steam API and per-source rights checks; listed titles do not imply API accessibility or permission to reuse guides.
- Approve any production dependencies, hosted services/storage location, budget or scope changes, and implementation start/milestones per `AGENTS.md`.

- Explicitly approve any API-key creation, external-account connection, or live Steam/OpenID request. Mocked Phase 1 work does not authorize these actions.

On disconnect, revoke the session and stop processing immediately; complete user-specific Steam-data deletion within 30 days. Empirical API/source checks are pre-integration gates, not prerequisites for starting mocked Phase 1. No API key, external account, or guide source was accessed as part of this documentation update.
