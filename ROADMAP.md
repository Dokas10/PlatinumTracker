# Platinum Tracker — Roadmap

**Version:** 0.1 | **Status:** Active development; implementation roadmap proposed

## Guiding approach
Deliver a thin vertical slice before expanding. Start with mocked provider responses; validate Steam access, OpenID behavior, and guide rights before any real external integration. Guide quality and rights clearance are product-critical.

## Phase 0 — Discovery and technical validation
**Goal:** resolve documentation and contract decisions; prepare gated provider validation.
- Review `PROJECT_SPEC.md` with Product, Architecture, Backend, Android, Research, and QA specialists.
- Define the validation procedure for Steam OpenID/Web API behavior, visibility restrictions, endpoint behavior, and guide-source rights. Run checks only at the approved pre-integration gate; do not infer availability or permissions.
- Complete ADR-001 through ADR-008 and finalize API contracts and data states.
- Keep the [pilot validation checklist](docs/phase0-validation-checklist.md) ready for the pre-integration gate. Local callback mechanics can be exercised with mocks and no public host.
- Confirm local workflow, key-registration requirements, privacy disclosures, retention, and zero-cost constraints. Default development uses local Android/backend processes, SQLite, mocked Steam responses, and an ignored local secrets file.

**Exit:** reviewed ADRs, API contract, and validation checklist; human approval to begin mocked-only Phase 1. Empirical API, OpenID, and source-rights checks are not Phase 0 exit requirements; they must pass before real external integration.

## Phase 1 — Mocked vertical slice
**Goal:** build and verify the backend/mobile flow against fixtures without contacting Steam or other guide sources.
- Extend the existing FastAPI foundation and configuration.
- Implement OpenID flow mechanics using mocked callback/assertion fixtures and local callback validation only.
- Add `DELETE /api/v1/account` to disable access and revoke sessions immediately, cancel sync, delete `manual_achievement_state`, `guide_step_progress`, 90-day operation history, account-lifetime idempotency records, and server-side pending guide-progress operations before responding; complete Steam-derived data deletion within 30 days.
- Store SteamID64 and create a 30-day opaque session via a single-use 2-minute handoff when Steam authentication is used; use Android Keystore-backed encrypted storage.
- Implement the provider adapter boundary and typed response mapping against mocked Steam fixtures.
- Exercise accessible, private, unavailable, partial, timeout, and error fixtures for library/schema/player state.
- Preserve private/unavailable/error outcomes distinctly from empty data.
- Add caching, timeout, retry, and rate-limit handling.
- Add backend tests using fixtures/mocks.
- The authentication flow must support the approved Steam login contract, but mandatory sign-in and guest-mode availability remain subject to the product decision in PROJECT_SPEC.md §14.6.

**Exit:** mocked end-to-end flows and acceptance criteria pass; no API key, external account, or live request has been used.

### M1 - Local HTTPS
**Status: Complete.** Android debug connects to `https://10.0.2.2:8000/` and trusts only the local development CA; cleartext is disabled in all variants. The backend uses Uvicorn native TLS. Follow the [local HTTPS setup](docs/local-https-development.md) for certificate generation, renewal, and CA changes. Production certificates and hosting are outside M1.

## Pre-integration validation and approval gate
Before real external integration, obtain explicit human approval to perform the proposed live validation. Then validate current Steam Web API/OpenID behavior and access limitations, and manually review retrieval/reuse rights for candidate guide sources. Record evidence, inaccessible cases, and permitted use in the pilot checklist. Creating API keys, connecting external accounts, and making live requests each require explicit approval. Do not proceed to real provider integration until validation results and a separate integration approval are recorded.

## Phase 2 — Android foundation and library
**Goal:** display the Steam library in a native app.
- Extend the existing Android app structure in the single `:app` module.
- Implement the Material 3 Dark Neon tokens and light/dark/system theme wrapper in `:app`, following [ADR-008](docs/decisions/ADR-008-android-design-system.md).
- Persist the theme mode with Preferences DataStore and wire it through the existing MVVM and manual dependency setup.
- Add and preview foundational feature-neutral Compose components in both themes; review accessibility contrast before migrating feature screens.
- Add navigation and networking; preserve manual dependency wiring and add no DI framework.
- Implement Steam connect browser flow.
- Import the complete accessible Steam Library and distinguish it from the Tracking List.
- Mark non-pilot Library games `Not yet supported` for achievement/achievement-guide features; allow any owned game to be added to Tracking.
- Implement app-open Library refresh and persisted snapshot retrieval; `GET /library` reads the latest snapshot without Steam calls. Do not schedule periodic or automatic background Steam sync.
- Implement Tracking List add/remove/order and library loading/empty/error/privacy/support states.
- Cache library data in Room.
- Live Steam/OpenID integration tasks are gated by explicit human approval. Until that approval is granted, implementation and testing must use mocked provider responses only.

**Mocked acceptance:** all phase acceptance criteria pass using fixtures, without external requests.

**Live integration acceptance:** evaluated separately, only after external validation and explicit human approval. Live integration is not required to complete mocked development.

## Phase 3 — Achievement tracker and synchronization
**Goal:** show reliable progress and keep it fresh.
- Implement game details and achievement list.
- Calculate completion counts/percentage.
- Keep `steam_achievement_state` distinct from `manual_achievement_state` and `guide_step_progress`.
- Implement app-open sync for the accessible Library and tracked supported pilot games; sync one supported game on Tracking addition or per-game refresh. Adding an unsupported game starts no Steam request.
- Never synchronize achievements for untracked or unsupported games; do not implement periodic/scheduled background Steam sync.
- Use a 30-second total budget including Library refresh, a 5-second Steam-call timeout, at most one transient retry, global `completed`/`partially_completed`/`failed` outcomes, and per-item `success`/`failed`/`timed_out`/`not_processed` outcomes.
- Enforce a 15-minute per-user cooldown and one manual per-game bypass per window.
- Enforce per-user in-flight locking and idempotency-key replay behavior.
- Rotate large Tracking Lists by oldest attempt first, then Tracking List order; stop at budget and continue only on a later app open or explicit refresh.
- Stop future per-game calls after untracking; allow an already-issued call to finish and derive the global result from its item outcome.
- Add separate Library/game item outcomes, persisted snapshot IDs, last successful timestamps, stale indication, and per-game manual refresh.
- Test duplicate/retried sync, budget exhaustion, unsupported games, track/untrack behavior, and conflict rules.
- Live Steam/OpenID integration tasks are gated by explicit human approval. Until that approval is granted, implementation and testing must use mocked provider responses only.

**Mocked acceptance:** all phase acceptance criteria pass using fixtures, without external requests.

**Live integration acceptance:** evaluated separately, only after external validation and explicit human approval. Live integration is not required to complete mocked development.

## Phase 4 — Curated guide system
**Goal:** provide trustworthy step-by-step guidance for selected games.
- Implement guide/source data models.
- Implement guide API and Android guide detail UI.
- Define editorial workflow and review checklist.
- Build a source registry and only permitted source-specific adapters; manual curation is the default.
- Curate a bounded set of guides for the four approved MVP pilot games, with claim-level evidence and separate rights clearance.
- Add missable, playthrough, difficulty, prerequisite, and spoiler metadata.
- Add source links, attribution, and verification dates.

**Exit:** pilot game has reviewed guides; every guide has traceable sources and editorial status; uncertainty is explicit.

## Phase 5 — Completion experience
**Goal:** help users plan 100% completion.
- Add a core remaining-achievement view and simple library filters; defer favourites and dashboard polish beyond MVP.
- Add guide availability indicators.
- Add recommended checklist ordering only where supported by verified guide data.
- Add preferences and explicit per-game refresh controls; do not add a periodic/background Steam-sync setting.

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
- Accepted ADRs and MVP defaults are approved; confirm any changes to them before implementation.
- No callback pattern remains undecided: custom URL scheme with state and S256 verifier is the MVP default in ADR-003. Final route/field naming may be confirmed during implementation planning.
- The four pilot games and IDs are approved. Validate permitted Steam API accessibility and per-source guide rights before live integration; those checks do not authorize substituting a different pilot or reusing content.
- Approve any production dependencies, hosted services/storage location, budget or scope changes, and implementation start/milestones per `AGENTS.md`.

- Explicitly approve any API-key creation, external-account connection, or live Steam/OpenID request. Mocked Phase 1 work does not authorize these actions.

The MVP has no separate account or Steam disconnect operation. Logout revokes only the current application session and does not delete the account or its data. Account deletion disables the account, revokes all sessions, stops further processing, and follows the deletion policy above. Empirical API/source checks are pre-integration gates, not prerequisites for starting mocked Phase 1. No API key, external account, or guide source was accessed as part of this documentation update.

## Product direction roadmap proposal

**Status:** Proposed from product discovery on 2026-12-14; not approved as a blanket implementation plan. The four-game support boundary, complete accessible Library, any-owned-game Tracking List, user-triggered Steam sync policy, server-authoritative manual guide-progress contract, separate 90-day history/account-lifetime idempotency retention, and deletion policy are approved in revised ADR-004/005/006/007. Other features remain proposals or unresolved scope. This section does not authorize external access.

### Decision gate — before expanding the MVP

Resolve whether mandatory sign-in/no guest mode is in MVP; remaining MVP-versus-future scope; DLC data completeness; guide publication/review states; measured storage capacity, alert thresholds, and ingress controls for account-lifetime idempotency records; source rights, operating costs, privacy, and generation/notification policies. Revised ADR-004/005/006/007 define the approved sync and cross-device progress contracts; this does not approve their implementation or any live Steam access.

### Proposed delivery sequence

| Priority | Proposed phase | Candidate scope and dependency |
|---|---|---|
| 1 | Account, Library, and Tracking List | Implement the approved complete accessible-library import and separate tracking membership/order. Any owned game may be tracked; mark unsupported entries `Not yet supported`. Confirm mandatory sign-in/no guest mode separately. Keep private or unavailable Steam data distinct. Use mocked OpenID/provider behavior until the existing external-access approval gates are satisfied. |
| 2 | Tracked-game achievements and sync | Implement revised ADR-004/005: tracked supported pilot games only, app-open/track-add/per-game triggers, no periodic background Steam sync, persisted Library snapshots, preserved stale state, bounded 30-second runs, and global/item outcomes. Validate DLC schema coverage before implementing the requested DLC-inclusive denominator and recalculation. |
| 3 | Shared achievement and progression guides | Extend the existing curated, English guide workflow with expandable/checkable steps, traditional and Game Modes sharing progress, spoiler controls, and separate achievement/general-progression entry points for approved supported games. Unsupported games have no guide access in the MVP. Any non-pilot general-progression guide scope is an unapproved future proposal requiring explicit approval; retain claim evidence, source rights, and review. |
| 4 | Offline use and cross-device `guide_step_progress` | Implement revised ADR-005's progress read/write contract, server-authoritative receipt-time Last Write Wins with sequence tie-breaker, request-bound operation IDs, canonical responses, 90-day detailed history, and account-lifetime minimal idempotency records that replay the original result after history expiry; then add the Room outbox and guide cache. Delete `manual_achievement_state`, `guide_step_progress`, and both operation-record classes on account deletion; reject and purge delayed client operations after revocation. Measure storage growth and establish capacity-based alerts and ingress controls before deployment without expiring records. Provide per-game/global cache controls and a storage limit; do not mix guide-step progress with achievement state or weaken account-deletion rules. |
| 5 | Guide generation and maintenance | Only after separate approval of source access/rights, cost, review, and publication workflow: add demand-aware, deduplicated generation jobs; use the updated priority (unlocked state, rarity/difficulty, collective demand, arrival); publish only evidence-supported steps, mark incomplete coverage clearly, and never publish an empty or speculative guide. Add selective source monitoring as a review trigger, never an automatic replacement. |
| 6 | Community validation and ratings | Add per-step validation/report states and review thresholds, suggestion intake, and game difficulty estimates/community ratings only after moderation, evidence, Steam-completion weighting, rating aggregation, sample-size, privacy, and abuse policies are defined. Reputation remains deferred. |
| 7 | Profile, journey, and rewards | Add the dashboard/profile summaries, one global XP/level curve, progress history, completion presentations, and purely visual earned cosmetics after XP/anti-farming and privacy decisions. Keep detailed statistics in Profile. New-achievement celebrations are in-app and deduplicated; they do not imply push notifications. |
| 8 | Business model and later possibilities | Revisit optional paid cosmetics and voluntary support only after approval of payment/legal/operational requirements. Public profiles/social, discovery, push notifications, ads, and per-game levels remain deferred or excluded as specified; do not infer approval from this proposal. |

Each phase needs explicit acceptance criteria, tests, privacy/source-rights review where relevant, and any required human scope/architecture approval before implementation. This proposal prioritizes the Library/Tracking List and core achievement loop before cost-sensitive generation and community/reward systems; exact release boundaries remain unresolved.
