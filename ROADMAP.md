# Platinum Tracker — Roadmap

**Status:** Active development | M4.2.1 delivery sequence approved. Execution requires authorization.

## Guiding approach
Deliver a thin vertical slice before expanding. Start with mocked provider responses; validate Steam access, OpenID behavior, and guide rights before any real external integration. Guide quality and rights clearance are product-critical.

## M4.2.1 — Delivery dependencies

[Product decisions T01–T09](PRODUCT_VISION.md#6-approved-technical-decisions) are approved requirements. Implementation still needs authorization. M1 local HTTPS, M2 backend mock authentication and M3 backend deletion are merged. The remaining phases below describe planned work, including Android integration.

[M42-01 through M42-08](docs/real-steam-integration-proposal.md#8-approved-decisions-and-specification-gates) govern the sequence below. Specify outstanding contracts before their affected phases. Start Android design early and validate provider feasibility before building the full Library and Tracking experience.

## Phase 0 — Discovery and technical validation
**Goal:** resolve documentation and contract decisions; prepare gated provider validation.
- Review `PROJECT_SPEC.md` with Product, Architecture, Backend, Android, Research, and QA specialists.
- Define the validation procedure for Steam OpenID/Web API behavior, visibility restrictions, endpoint behavior, and guide-source rights. Run checks only at the approved pre-integration gate; do not infer availability or permissions.
- Complete ADR-001 through ADR-008 and finalize API contracts and data states.
- Keep the [pilot validation checklist](docs/phase0-validation-checklist.md) ready for the pre-integration gate. Local callback mechanics can be exercised with mocks and no public host.
- Confirm local workflow, key-registration requirements, privacy disclosures, retention, and zero-cost constraints. Default development uses local Android/backend processes, SQLite, mocked Steam responses, and an ignored local secrets file.

**Exit:** reviewed ADRs, API contract, and validation checklist; human approval to begin mocked-only Phase 1. Empirical API, OpenID, and source-rights checks are not Phase 0 exit requirements; they must pass before real external integration.

## Phase 1 — Mocked vertical slice

**Progress after M3.** M1 local HTTPS and M2 backend authentication are complete. [Decisions 31–48 and validation results](docs/phase1a-technical-readiness-proposal.md) cover authentication hardening and the required backend CI check. Android still needs the mock sign-in flow, callback handling, encrypted session storage and mandatory first-launch gate. M3 backend deletion merged into `master` in [PR #8](https://github.com/Dokas10/PlatinumTracker/pull/8) at `4834954`. Live provider work requires separate approval. The phase exit remains open.
**Goal:** build and verify the backend/mobile flow against fixtures without contacting Steam or other guide sources.
- Extend the existing FastAPI foundation and configuration.
- Implement OpenID flow mechanics using mocked callback/assertion fixtures and local callback validation only.
- Use the approved mock authentication response (`identity_source: "mock"`, `mock_subject`, `steamid64: null`); never present it as a real Steam account or fabricate a SteamID64. A real Steam identity requires separate approval.
- Enforce the reference-based callback: the custom-scheme URL contains only a non-authorizing `attempt_id` or is bare; Android submits `attempt_id` and the PKCE verifier over verified HTTPS, and the backend validates the attempt and atomically consumes the single-use handoff. No authentication credential appears in a URL; the access token is returned only in the HTTPS response body.
- Enforce a 10-minute server-side login-attempt validity period; expired attempts cannot be authorized, completed, or exchanged, and the client must start a new attempt. Retain expired attempt records for 24 hours after expiry, then purge them without extending validity. Under Decision 29, retained-expired, unknown, and purged attempts all use the same unchanged HTTP `410 Gone`/`login_attempt_expired` response; do not disclose attempt existence or use `401 invalid_session`. Android starts a new attempt without clearing an existing session. Keep the separate handoff TTL at 2 minutes and authenticated-session TTL at 30 days; periodically remove consumed or expired handoff records.
- Require HTTPS for authentication session exchange in every environment. The approved local architecture uses each developer's individual CA, a backend certificate with IP SAN `10.0.2.2`, Uvicorn native TLS, Android debug-only CA trust, hostname/IP verification, and no cleartext traffic. Production certificate/hosting work remains separate and unauthorized.
- Implemented in M3: `DELETE /api/v1/account` with an atomic initial transaction that disables the account, revokes active sessions, and creates the unique pending deletion operation. A confirmed rollback returns `503 deletion_not_started`; an indeterminate initial commit returns `503 deletion_status_unknown` without starting another operation or cleanup; mandatory cleanup failure after durable start returns `503 deletion_incomplete`; an indeterminate final deletion commit returns `503 deletion_finalization_unknown` without success. Reconcile before retry: `active` plus no operation is normal and a new request may start; `deleting` plus an operation resumes recovery; `deleting` without an operation is inconsistent and requires Decision 25's fail-closed handling and explicit reconciliation, with no reactivation, operation recreation, cleanup, or success response; account and operation both absent means completed. Use the existing generic server-error behavior for that known inconsistent state, not a new deletion-specific HTTP status or error code. Android must not infer deletion, terminate the current session, automatically retry, or initiate another deletion request. An unknown persisted state uses the uncertainty contract for that transaction phase. Keep the account disabled, reject account-scoped operations, and retry idempotently across restarts. Delete all account-owned state and the pending operation atomically after mandatory cleanup. Return `202` only for remaining Steam-derived cleanup after mandatory deletion completes; finish that cleanup within 30 days. Never recreate/reactivate a user or retain a `deleted` account state, tombstone, or identifying authentication record after success; use no external queue, infrastructure, or additional dependency.
- Implement the provider adapter boundary and typed response mapping against mocked Steam fixtures.
- Exercise accessible, private, unavailable, partial, timeout, and error fixtures for library/schema/player state.
- Preserve private/unavailable/error outcomes distinctly from empty data.
- Add caching, timeout, retry, and rate-limit handling.
- Add backend tests using fixtures/mocks.
- Require an authenticated session before first launch and before all application functionality; no guest mode or guest fallback. Phase 1 uses mocked authentication only. Mandatory authentication does not authorize live Steam/OpenID requests or external account connections.

**Exit:** mocked end-to-end flows and acceptance criteria pass; no API key, external account, or live request has been used.

### M1 - Local HTTPS
**Status: Complete.** Android debug connects to `https://10.0.2.2:8000/` and trusts only the local development CA; cleartext is disabled in all variants. The backend uses Uvicorn native TLS. Follow the [local HTTPS setup](docs/local-https-development.md) for certificate generation, renewal, and CA changes. Production certificates and hosting are outside M1.

### Phase 1A — Backend authentication readiness (M1–M3 baseline)

**Status:** M1 local HTTPS is implemented and merged; M2 mock authentication and core persistence (`0002_auth_persistence.sql`) are complete and merged in [PR #5](https://github.com/Dokas10/PlatinumTracker/pull/5); M3.3–M3.6 implement durable account deletion, recovery and local monitoring. M3.7.1 resolved F01–F04 and M3.7.2 passed independent review. [PR #8](https://github.com/Dokas10/PlatinumTracker/pull/8) merged at `4834954`. [Post-merge CI](https://github.com/Dokas10/PlatinumTracker/actions/runs/50429039372) passed all 284 tests and three coverage gates. See [Phase 1A Technical Readiness Proposal](docs/phase1a-technical-readiness-proposal.md). This does not authorize production certificate/hosting decisions, live Steam/OpenID requests, or other work outside the authorized scope.

- The Android debug URL is `https://10.0.2.2:8000/`; cleartext is disabled and the debug-only CA trust configuration is in place. Each developer must create a local CA and certificate with IP SAN `10.0.2.2`, install only the public CA in the ignored debug resource, and validate chain and hostname/IP verification. Production certificate/hosting configuration is outside this decision.
- Decisions 26–29 approve the reference-based callback, 24-hour post-expiry retention, and one uniform `410 Gone`/`login_attempt_expired` contract for retained-expired, unknown, and purged attempts. Verify no existence disclosure, no use of `401 invalid_session`, and Android starts a new attempt without clearing an existing session.
- Decisions 13–25 approve the SQLite deletion model, atomic initial/final transactions, four distinct `503` error contracts, Equal Jitter from the very first retry (30-second initial interval; randomly selected 15–30-second first actual delay), indefinite retries capped at a one-hour interval, startup scan, 30-second polling, five-minute leases renewed every minute, fencing/idempotency, exact Warning/Page thresholds, privacy-safe logs/metrics/heartbeat, and reconciliation distinctions. Decision 24 confirms `active` plus no operation is normal; `deleting` plus no operation is inconsistent and must fail closed. Decision 25 approves the existing generic server-error behavior for that inconsistent state, without a new deletion-specific HTTP status or error code; Android must not infer deletion, terminate the session, retry, or initiate another deletion request. Explicit reconciliation is required. `deletion_worker_health` is optional when an equivalent heartbeat exists. External alert-delivery provider selection is intentionally deferred; no provider, queue, service, or new dependency is authorized. Future Steam-only `202` cleanup tracking remains a separate integration design; Phase 1A is mocked-only.
- Mandatory authentication with no guest mode is approved. Implement the first-launch session gate using mocked authentication; this does not authorize live Steam/OpenID requests.

Decisions 13–25 define the approved persistence, recovery, monitoring, uncertainty, and account-state behavior. Decision 24 distinguishes the normal `active`/no-operation state from the inconsistent `deleting`/no-operation state; Decision 25 specifies existing generic server-error handling for the latter and the Android response behavior. Decision 22 defines final-commit uncertainty, while Decision 20 defines initial-transaction uncertainty. M1 local HTTPS and M2 mocked authentication are implemented; Decisions 49–52 cover lease expiry accounting, inconsistent states, mock generations and permanent session removal in M3. Private/unavailable Library behavior may be deferred to the future Library integration milestone. Phase 1A remains mocked-only; these decisions do not authorize live Steam/OpenID requests or external-account connections.

### Phase 1B — Android planning and design system (T07, T09, M42-08)

Apply the design system incrementally from the first Android implementation.
- Extend the existing Android app structure in the single `:app` module.
- Implement the Material 3 Dark Neon tokens and light/dark/system theme wrapper in `:app`, following [ADR-008](docs/decisions/ADR-008-android-design-system.md).
- Use per-account Preferences DataStore under T07, without cross-device sync. Include theme, pin, last game, spoiler reveals, onboarding and celebration controls.
- Add and preview foundational feature-neutral Compose components in both themes; review accessibility contrast before migrating feature screens.

### Phase 1C — Android mock authentication (T03, T06, M42-07)

- **1C.1–1C.2** — Encrypted session storage, persistent PKCE, browser callback and UUID validation via `GET /api/v1/me` (D56–D58). Mock transport is debug-only.
- **1C.3** — Implemented locally. AuthGate protects startup, resume and navigation. Debug supports browser mock login and verified Profile identity. Release remains locked without an approved provider.
- **1C.4** — Implemented locally. Profile logout and deletion use the mock HTTPS endpoints. D60 distinguishes revocation, rollback, incomplete deletion and uncertain outcomes. Only confirmed local cleanup resumes automatically. Server reconciliation remains explicit.
- Use the authenticated mock browser flow with static four-game disclosure. Keep optional onboarding separate from access control.
- Specify session validation and local cleanup before implementation. Test callback interception, restoration, logout and M3 failure paths.

### Phase 1D — Multi-user security (M42-01–03)

- Implemented locally under D61–D62. The backend chooser supports two mock identities. Migration 0004 isolates the mock domain and applies the hybrid D51 barriers at both deletion commits. Android checks both the subject and UUID. Regression coverage includes concurrent binding, exchange, rollback, recovery, cross-account isolation and recreation.
- Before live authentication, specify browser binding, nonce retention, domain and library suitability. Review aggregate disruption before scaling.

## Pre-integration validation and approval gate
Before real external integration, obtain explicit human approval to perform the proposed live validation. Then validate current Steam Web API/OpenID behavior and access limitations, and manually review retrieval/reuse rights for candidate guide sources. Record evidence, inaccessible cases, and permitted use in the pilot checklist. Creating API keys, connecting external accounts, and making live requests each require explicit approval. Do not proceed to real provider integration until validation results and a separate integration approval are recorded.

Run independent, separately authorized experiments (M42-02, M42-04–06, M42-08). Require a privacy policy before real use. Start with the Product Owner only. Later participation by two or three volunteers requires approval. Stop for any cost, security or privacy risk or terms conflict.

- A — Validate browser binding, callback delivery, replay rejection and OpenID verification.
- B — Validate key eligibility, terms, registration, accounting window, visibility and base plus DLC evidence.
- C — Measure sequential performance within the existing budget and simulate quota failures locally.

**Integration gate:** Require all three evidence records and separate authorization. Integrate the real adapter with isolated environments, persistent global quota accounting including retries, and shutdown tests preserving logout and deletion before full Phase 2.

## Private experimental infrastructure — planning only

[D99–D104 and INF transition criteria](docs/private-experimental-infrastructure.md) record approved architecture direction. No operational work is authorized.
- INF.0 feasibility → INF.1 synthetic ARM qualification → INF.2 isolated infrastructure → INF.3 recovery rehearsal → INF.4 owner-only launch decision.
- The Product Owner approved temporary D101 strategy A exclusively for their own private experimental use and explicitly accepted possible irreversible loss of all personal data with no personal RPO or RTO guarantee. Exclude personal data from backups, automatic snapshots and recovery artifacts.
- Wider participation requires prior qualification and approval of candidate C. Security, privacy, A/B/C and separate integration approvals remain mandatory.

## D78 — Phase 2A: Synthetic Library foundation

**2A.1–2A.5 implemented and tested locally.** Later milestones require separate authorization. The Library work below may precede completion of experiments A, B and C. Use only authenticated mock sessions and deterministic synthetic libraries. Keep the worktree, runtime environment, databases, emulator data and build artifacts independent of A.2 and the agent configuration worktree. Never read or reuse private experiment state.

| Milestone | Deliverable | Acceptance evidence |
|---|---|---|
| 2A.1 | Synthetic Library fixtures for the existing mock identities | Repeatable account isolation and scenario tests described below |
| 2A.2 | Account-scoped SQLite snapshots and authenticated `GET /api/v1/library` under ADR-005 | Page a large fixture without gaps or duplicates. On replacement, verify `409 snapshot_changed` and restart the read with the current ID. No provider calls. |
| 2A.3 | Retrofit, repository, ViewModel and Room cache | On the emulator, verify snapshot identity across pages, restart, offline access under T06 and account switching without cross-account display. |
| 2A.4 | Compose Library using the approved design system, search, filters and responsive grid | Check both themes and large lists. Display unsupported entries as `Not yet supported` without tracking or guide actions. |
| 2A.5 | Loading, empty, private, unavailable, error and stale states | Preserve the last successful snapshot on refresh failure. Verify first failure without a snapshot, recovery and account-scoped cleanup after confirmed deletion. |

### 2A.1 acceptance criteria

- For the same mock subject and scenario, repeated loads and process restarts yield identical game IDs, titles, support classifications and ordering. Each game appears once per library.
- Exercise separate scenarios with the two existing mock identities. Include a successful empty library (`[]`), a library large enough to span multiple pages and two non-empty libraries sharing some games with at least one exclusive game each. Distinguish an empty result from unavailable data or no successful snapshot.
- Resolve the account from the validated mock session. Scope user state by internal UUID. Test alternating and concurrent access, rejection of invalid sessions and recreation with a new UUID. Shared game IDs must not expose another account's membership or restore deleted state.
- Keep synthetic provenance explicit in fixtures and demonstrations. Preserve `identity_source: "mock"` and `steamid64: null`. The public four-game catalog determines support only. Fixture membership supplies no evidence of Steam ownership, achievements or completion. Verify zero external requests.

### 2A.1 implementation and verification

The [synthetic Library service](backend/app/services/synthetic_library.py) validates the session on every load. The mock subject selects a fixed template and the authenticated internal UUID scopes the immutable result. Recreating an account yields the same template under a new UUID. No per-user Library state is stored or restored.

| Internal scenario | fixture-user-001 | fixture-user-002 |
|---|---|---|
| SMALL (default) | Portal 2, Hades and two synthetic titles | Portal 2, Stardew Valley, Terraria and two synthetic titles |
| EMPTY | Available, zero entries | Available, zero entries |
| LARGE | 516 entries | 517 entries |

Both small libraries share Portal 2 and one synthetic title. LARGE adds the same 512 unsupported titles to each small library. Numeric identifiers in the 9,000,000 range are local fixture keys only. The internal scenario selector is never an identity selector. Every result explicitly identifies its synthetic source. No provider ownership, snapshot, API, Tracking or synchronization behavior is implied.

Run `python -m pytest -q tests/test_synthetic_library.py tests/test_multi_identity.py tests/test_game_catalog.py` from `backend`. The [fixture tests](backend/tests/test_synthetic_library.py) use disposable authentication databases, fresh Python processes and concurrent session reads.

### 2A.2 implementation and verification

[D79–D85](docs/decisions/ADR-005-api-contract.md#d79d85--phase-2a-mock-contract) and [ADR-006](docs/decisions/ADR-006-persistence-provenance.md#d83d85--synthetic-library-persistence) govern the synthetic snapshot store. Successful mock login seeds SMALL only when missing. EMPTY and LARGE are available through internal fixture materialization for tests. The authenticated read-only endpoint pages 50 entries by default, up to 100. Initial absence, failed initialization and successful empty results remain distinct. A failed initialization preserves the session and waits for another login.

Run `python -m pytest -q tests/test_library.py` from `backend` for migration, restart, provenance, pagination, concurrent reads and writes, cross-account isolation, rollback and deletion recovery. No Android client, public write endpoint, Tracking change, sync trigger or provider integration is included.

### 2A.3 Android Library validation

[D86](docs/decisions/ADR-003-auth-session.md#d86--durable-android-logout-approved) hardens local logout and distinguishes incomplete cleanup from uncertain invalidation. Regression coverage includes interrupted cleanup, offline restart, credential key failures and callbacks. Independent review accepted the fixes for DataStore corruption and consecutive cleanup failures.

The debug Retrofit repository exposes synthetic Library state through AuthViewModel and StateFlow. A snapshot conflict discards all staged pages and permits one fresh read against the reported snapshot. A second conflict or a failed read leaves the last valid cache intact.

Unit tests cover 517 entries, interrupted reads, 401, concurrent logout and account changes. Isolated emulator tests use synthetic page responses with real Room and Android Keystore to verify migration, rollback, database reopening and offline account isolation. These tests do not establish live network interoperability.

### 2A.4 Compose Library

The authenticated Library observes the current account's snapshot. Search and All / Supported filters operate on the full alphabetical list. The adaptive grid uses stable app IDs and decorative illustrations. Tracked remains disabled. Detail pages expose only synthetic metadata and support status. Supported titles open on Journey without fabricated progress. Unsupported titles have no journey, tracking or guide controls.

For visual checks, run `LibraryUiTest.browseSyntheticLibraries` on a dedicated offline emulator with the Debug and AndroidTest APKs. The test supplies synthetic states directly to AuthGate for 4, 0 and 517 games. Add the instrumentation argument `inspect` with `DARK`, `LIGHT` or `SYSTEM` to interact with the large list for two minutes. This exercise does not require the backend or validate a network exchange.

### 2A.5 Library state and lifecycle validation

Only a successful snapshot with zero entries counts as empty. A missing snapshot, private or unavailable result, changed snapshot, invalid page, unreadable cache and offline access have distinct messages. Keep the latest valid copy visible with its UTC timestamp, including the previous refresh failure when a later read fails. Reject regressing metadata and stale-to-fresh transitions on an unchanged ID. No automatic refresh or retry is introduced.

Directed checks passed locally (26 Python, 38 Android unit and 9 instrumented tests, Debug and Release builds). Private and stale responses use ADR-005 test inputs only. The mock API still follows D79–D85. Independent review accepted the fixes for metadata rollback and missing refresh information.

The opt-in Android test uses a disposable TLS trust root in an isolated Debug build. From `backend`, run `python -B -m tests.library_https_fixture <leaf.pem> <key.pem>` with a disposable certificate valid for IP 127.0.0.1. Reverse TCP port 18453 on the isolated emulator only and run `LibraryHttpsTest` with `libraryHttps=true`. The process binds only to loopback, uses temporary SQLite and selects the existing large scenario. Remove the reverse mapping and stop the process after the run. Never use an existing account database or production credentials.

The test submits mock selection programmatically and exercises the callback exchange, /me, six-page HTTPS reads for both accounts (516 and 517 entries), logout and deletion through FastAPI. It interrupts the second response client-side, reopens Room and DataStore and simulates a connectivity failure at /me. This covers storage reopening, not an OS process kill or interactive browser sign-in.

### Phase 2A consolidated validation

The Product Owner confirmed final visual acceptance and manual TalkBack validation and authorized publication. Integration into master requires separate approval. Independent QA accepted the Room v1 to v2 migration checks and the protection against older or conflicting refresh metadata across snapshot IDs.

Debug and Release builds passed, along with 85 Android unit tests and 12 instrumented tests. The full backend suites used the same Python 3.14 environment, branch measurement and official coverage checker. Both passed all three gates.

| Revision | Backend tests passed | Lines | Branches | Combined |
|---|---:|---:|---:|---:|
| master `7a71d70` | 307 | 97.73% | 95.24% | 97.29% |
| Phase 2A | 333 | 98.26% | 95.90% | 97.84% |

A separate disposable process-death test recovered 516 games offline, then interrupted logout after the durable marker but before cache deletion. The next process completed cleanup and stayed signed out. Under D86, process death before any durable barrier succeeds can still leave an unexpired session recoverable offline.

Scrolling 517 games in a software-rendered Debug emulator produced 87 janky frames out of 252 (34.52%), with median frame time 38 ms and p95 61 ms. Physical-device performance remains unverified. M42-08 still gates real integration.

### Dependencies outside 2A

M42-08 remains binding. Full Phase 2 requires A/B/C evidence, separate integration approval and the integration gate above. Defer real authentication, Library import, key and quota handling, provider performance and visibility assumptions, DLC evidence and live synchronization. Keep functional Tracking outside 2A until the remaining reactivation and synchronization contracts are resolved. Synthetic results cannot satisfy live acceptance.

## Phase 2B — Synthetic Tracking (D87–D91)

**Phase 2B accepted by the Product Owner and independent QA. All 30 manual criteria passed (18/18 for 2B.4 and 12/12 for 2B.5).** See the [decision record](docs/phase2b-synthetic-tracking.md) and [HTTP contract](docs/decisions/ADR-005-api-contract.md#tracking-list). This limited exception follows 2A and does not unlock full Phase 2. Use isolated mock identities and synthetic snapshots only. No Steam, sync, invented progress or offline changes.

| Proposed milestone | Acceptance evidence |
|---|---|
| 2B.1 — Persistence | Versioned migration, uniqueness by UUID/game, durable global order and revision, restart and mandatory deletion recovery. Snapshot or support loss preserves state and occupied slots. |
| 2B.2 — API | Authenticated conditional writes, fresh versus stale retries, five-slot contention and atomic manual exchange with rollback. Use additional supported fixtures only in tests. |
| 2B.3 — Android data | Account-scoped cache and validator, offline reads only, explicit reconciliation, late-write protection, D86 logout and deletion. |
| 2B.4 — Tracking and Library | Reuse the approved UI. Active, Paused and empty Archived tabs, manual selection at capacity, tab reorder and alphabetical Tracked intersection across all states. |
| 2B.5 — Integration | Verify T07 pins, accessibility, both themes, multi-device races, unavailable Library management, account switching and no sync requests or fabricated achievements. |

### 2B.2 — Local API evidence

Authenticated FastAPI routes under `/api/v1/me/tracked-games` reuse the 2B.1 transaction.
GET is read-only. Conditional PUT, DELETE and order changes return the collection ETag.
The mock API reports synthetic provenance and never initiates sync.

Local Python 3.14, disposable SQLite and HTTPS ASGI transport, no external traffic.
From `backend`, `python -B -m pytest -q -p no:cacheprovider tests/test_tracking_api.py tests/test_tracking.py tests/test_library.py tests/test_auth_api.py` passed 205 tests.
Coverage of behavior includes competing devices for the fifth slot, explicit exchange,
rollback, replay, stale and foreign validators, lost eligibility, missing snapshots,
session expiry, deletion, strict JSON and media types, and OpenAPI request schemas.
Independent static QA found no blocking issues. Both follow-ups (OpenAPI and media
type regressions) were addressed before the final run. No Android or live validation.

### 2B.3 — Android Tracking data and lifecycle

The mock Debug provider uses Retrofit and the existing session fence. The authenticated
ViewModel exposes a StateFlow without adding a screen. Reuse Room v2 encrypted blocks
with a distinct Tracking namespace, key and authenticated scope per environment and
UUID. No schema change is needed. A single Room transaction replaces the complete
synthetic GET and its strong ETag. D86 cleanup attempts both caches before removing
the marker. Logout, expiry and account changes lock the observable state.

Keep the last valid list readable offline until local session expiry. Never enqueue
changes. Send the reviewed If-Match once. Reconcile a partial response, 412 or uncertain
outcome by GET only. If reconciliation fails, keep the old pair read-only until a
valid GET and fresh intent. Never transfer write eligibility across sessions.

Local evidence: 47 targeted JVM tests passed (TrackingRepository, AuthViewModel,
MockLogin and LibraryRepository), plus four instrumented TrackerDatabase and
LibraryCache tests on an isolated emulator. Verified v1 to v2 migration, preserved
health and Library data, encrypted scope separation, rollback and database reopen.
Debug and Release assembled offline with a disposable Debug CA. Retrofit requests
were intercepted locally. No live backend or provider was contacted. Restart evidence
covers repository reconstruction and Room reopen, not OS process termination.
Independent QA approved after the failed-reconciliation write guard was added.

### 2B.4 — Tracking interface and visual acceptance

The authenticated shell now shares the 2B.3 StateFlow across Library and Tracking.
Use Track on a supported Library card or its detail screen. Manage moves a journey
within its tab or opens a non-destructive removal confirmation. The global list
retains the other tabs' positions. No synthetic achievement or completion values
are rendered. Archived stays empty without verified evidence.

Local evidence: 18 targeted JVM tests (TrackingScreen, LibraryScreen, TrackingRepository,
AuthViewModel) and three instrumented tests passed on an isolated emulator.
Run LibraryHttpsTest with both libraryHttps=true and trackingUi=true using the
disposable loopback fixture described in 2A.5. The test binds a mock grant and the
516-game response to AuthGate and exercises actual Compose controls, AuthViewModel,
Retrofit, encrypted Room and FastAPI over verified HTTPS. It checks additions, order,
pause, resume, empty archive, removal, filtering and the final server membership.
LibraryUiTest covers the existing Library flows plus explicit full-capacity selection,
offline controls, conflict and error presentation with injected states. The six-game
case is test-only. It does not extend the pilot catalog or exercise a live sixth game.

#### Product Owner checklist — approved (18/18 criteria, grouped below)

- [x] In Mystic Neon and Crimson Gold, check card artwork, legible actions, outlines,
      capacity and tab selection. Repeat with System, large text and landscape.
- [x] Search Library and track two supported games. Confirm unsupported entries have
      no Track action. Tracked remains alphabetical and includes paused entries.
- [x] Move a game up and down under Manage. Pause it, inspect Paused and resume it.
      Confirm the active count and empty Archived explanation without invented progress.
- [x] Cancel removal, then confirm it. Verify the Library entry remains and can be added again.
- [x] Check read-only offline content, loading, retry and version-conflict messages.
      Check TalkBack labels, focus, selected tabs and 48 dp targets. Use only test fixtures
      to check the five-slot chooser and verify cancellation leaves the list unchanged.

### 2B.5 — Home and Game Detail integration

T07 selects the active pin, last active game viewed, most recently added active
game, then the start prompt. The display order does not determine recency. Equal
addition timestamps use App ID as a deterministic tie-breaker. Local DataStore
preferences are scoped by environment and UUID and reference the membership by
App ID and addition timestamp. Pause and archive skip the pin without erasing it.
A confirmed removal clears matching selections before reconciliation. An updated
collection also reconciles remote removals. A retained game missing from Library
remains manageable from Tracking even when its detail is unavailable.

**Consolidated local validation against the 2A baseline at 523720b — 464 tests passed**

- Backend: 351 passed. CI-equivalent pytest-cov branch measurement and the official
  checker passed lines 1358/1379 (98.48%), branches 293/304 (96.38%) and combined
  1651/1683 (98.10%). Coverage tools ran from a temporary directory.
- Android: Gradle test ran 100 JVM tests. All passed. Debug and Release assembled.
  All 13 instrumented tests passed on isolated API 37 with a disposable TLS root,
  loopback FastAPI, temporary SQLite, libraryHttps=true and trackingUi=true.
  Two authenticated clients for one mock account raced the same version. One
  received 200, the other 412, with one resulting membership. Account switching,
  logout, confirmed deletion and isolation were exercised without a provider.
- Separate Android process-death runs used LibraryHttpsTest with trackingDeath=seed,
  interrupt and recover. The host verified each PID disappeared after force-stop.
  With loopback disconnected, the next process opened the 516-game cache, Tracking
  and pin offline. A second stop after the D86 marker and before cache deletion
  was followed by completed cleanup and signed-out access. Repeating with
  removePin=true confirmed a real DELETE 204 followed by an interrupted GET did
  not restore the removed pin or last visit after restart. The previous pair
  remains read-only until reconciliation. The original D86 pre-barrier risk remains.
- Independent QA approved the T07 fixes for removal and in-detail reactivation.
  Added the suggested DataStore restart regression. Delayed preference emissions
  cannot overwrite a newer local selection. No CI or physical-device result is claimed.

| Library scrolling, 517 games | Janky frames | Median | p95 |
|---|---:|---:|---:|
| 2A recorded reference | 87/252 (34.52%) | 38 ms | 61 ms |
| 2B Debug emulator | 49/206 (23.79%) | 34 ms | 57 ms |

The 2B sample used LibraryUiTest in Dark inspection mode, software rendering,
eight swipes and Android gfxinfo. This measures the synthetic Library grid, not
network latency. Different frame counts and uncontrolled emulator load limit the
comparison. Visible stutter remains possible. Real Steam integration stays gated.

#### Complementary Product Owner checklist — approved (12/12 criteria, grouped below)

- [x] Check the empty Home prompt, add two games and reorder them. The newest
      remains featured until another active detail is viewed or a pin is chosen.
- [x] Pin a game, open another, pause the pin and resume it from Game Detail.
      Verify the restored priority, then unpin and check the last active visit.
- [x] Remove the pinned game and add it again. Confirm the old pin does not return.
      Check offline reopening, account switching and return navigation.
- [x] Check Dark, Light, System, large text, landscape, TalkBack focus, labels
      and announcements. Confirm there is no invented progress or Steam action.

## Phase 2 — Library and Tracking (T01, M42-06)
**Goal:** display the accessible Steam Library and manage Tracking.
- Wire Home, Library, Tracking and Profile with manual dependency injection. Use T07 Home priorities and test pin retention during pause/archive and clearing on removal.
- Persist explicit reactivation before any eligible sync. At capacity the user chooses which game to pause. Never pause automatically.
- Import the complete accessible Steam Library and distinguish it from the Tracking List.
- Show unsupported games as `Not yet supported` in the Library only. Restrict Tracking to supported owned games.
- Implement app-open Library refresh and persisted snapshot retrieval; `GET /library` reads the latest snapshot without Steam calls. Do not schedule periodic or automatic background Steam sync.
- Implement online Tracking changes, display order, T01 state transitions and Library loading/empty/error/privacy states. Enforce five active slots atomically per account. Preserve progress on removal and re-addition.
- Cache library data in Room.
- Live Steam/OpenID integration tasks are gated by explicit human approval. Until that approval is granted, implementation and testing must use mocked provider responses only.

**Mocked acceptance:** all phase acceptance criteria pass using fixtures, without external requests.

**Live integration acceptance:** evaluated separately, only after external validation and explicit human approval. Fixture tests remain independent. They cannot replace the integration gate before full Phase 2 implementation.

## Phase 3 — Synchronization and history (T02, T04, M42-04–06)
**Goal:** show reliable progress and keep it fresh.
- Calculate current base plus DLC completion separately from T04 verified milestones. Require complete evidence and a fresh shared schema (initial TTL 24 hours) for new milestones. Deduplicate per account, game and deterministic hash of sorted achievement identifiers. Test changed sets with equal counts, unknown dates, repeat sync and account deletion.
- Keep `steam_achievement_state` distinct from `manual_achievement_state` and `guide_step_progress`.
- T02 refreshes the accessible Library and active supported achievements at app open. Request one game on addition/reactivation or manual refresh in any tracked state.
- Never synchronize achievements for untracked or unsupported games; do not implement periodic/scheduled background Steam sync.
- Use a 30-second total budget including Library refresh, a 5-second Steam-call timeout, at most one transient retry, global `completed`/`partially_completed`/`failed` outcomes, and per-item `success`/`failed`/`timed_out`/`not_processed` outcomes.
- Enforce a 15-minute per-user cooldown and one manual per-game bypass per window. The bypass restarts the 15-minute window and stays consumed throughout it.
- Enforce per-user in-flight locking and idempotency-key replay behavior.
- Order eligible active games sequentially, never synchronized first, then oldest attempt, then Tracking List order; stop at budget and continue only on a later app open or explicit refresh.
- Check eligibility per dispatch. Allow in-flight persistence after pause, archive or removal without restoring Tracking. Continue other games. Block dispatch and persistence on account deletion.
- Add separate Library/game item outcomes, persisted snapshot IDs, last successful timestamps, stale indication, and per-game manual refresh.
- Test duplicate/retried sync, budget exhaustion, unsupported games, track/untrack behavior, and conflict rules.
- Live Steam/OpenID integration tasks are gated by explicit human approval. Until that approval is granted, implementation and testing must use mocked provider responses only.

**Mocked acceptance:** all phase acceptance criteria pass using fixtures, without external requests.

**Live integration acceptance:** evaluated separately, only after external validation and explicit human approval. Fixture tests remain independent. They cannot replace the integration gate before full Phase 2 implementation.

## Phase 4A — Journey and curated guides (T08)
**Goal:** provide trustworthy step-by-step guidance for selected games.

- Open Game Detail on Journey with Achievements and Overview.
- Implement guide/source data models.
- Implement guide API and Android guide detail UI.
- Define editorial workflow and review checklist.
- Build a source registry and only permitted source-specific adapters; manual curation is the default.
- Curate a bounded set of guides for the four approved MVP pilot games, with claim-level evidence and separate rights clearance.
- Add missable, playthrough, difficulty, prerequisite, and spoiler metadata.
- Add source links, attribution, and verification dates.

- Use verified editorial rules and conditional guidance. Hide minor and major spoilers across all surfaces with reversible per-item reveal. Display versions, limitations and a reporting option once specified. AI is limited to internal editorial assistance.

**Exit:** pilot game has reviewed guides; every guide has traceable sources and editorial status; uncertainty is explicit.

## Phase 4B — Offline delivery (T05–T07, M42-07)
- Automatically cache tracked content by T05 priority, with account isolation and stale markers. Store offline step changes immediately. Deliver in the foreground on reconnect or online reopen only after session validation. Keep server conflict, operation replay and retention rules. Never trigger Steam.
- Persist progress and outbox atomically. Deliver in the foreground with a validated session. Retry with exponential jitter starting at 5–10 seconds and capped at five minutes. Preserve server-receipt LWW with sequence tie-breaker, canonical progress, version isolation, 90-day history, account-lifetime replay and deletion cleanup. Measure capacity and establish alerts and ingress controls before deployment.
- Test restart and account switching. A bare 401 suspends queued work until the original account reauthenticates. Confirmed deletion clears local data and pending operations. Preserve specific deletion failure behavior.

**Exit:** verify authoritative reconciliation, protected offline logout and deletion across restarts without triggering Steam.

## Phase 5 — Visual consolidation and completion experience
**Goal:** help users plan 100% completion.
- Add remaining-achievement views and Library filters. Validate Home pinning and completion-independent journey states.
- Add guide availability indicators.
- Add recommended checklist ordering only where supported by verified guide data.
- Add preferences and explicit per-game refresh controls; do not add a periodic/background Steam-sync setting.

**Exit:** user can select a game, see what remains, and follow available guides without unsupported completion guarantees.

## Phase 6 — Possible alpha hardening (separate approval required)
**Goal:** prepare a stable private alpha.
- Security/privacy review and backend authorization tests.
- Android accessibility/UI review.
- Database migration and failure-mode tests.
- Rate-limit and battery impact review.
- Setup documentation and human acceptance test.

**Exit:** document acceptance evidence and limitations for a separate decision. P34 remains pending.

## Deferred
T10–T12 remain deferred. Future catalog tiers, custom goals, social features, distinctions without XP, notifications, cosmetics and voluntary support need separate review. Questbound remains a commercial finalist. Platinum Tracker stays the technical name. P34 is unresolved. Other platforms, advanced route planning, automated generation and hosting are outside the current plan.

## Prioritization
Prefer correctness and traceability over breadth. A small number of accurate, reviewed guides is better than broad but unreliable coverage.

## Human approvals still required
- Accepted ADRs and MVP defaults are approved; confirm any changes to them before implementation.
- Decisions 26–29 approve a custom-scheme reference callback, server-side authentication handoffs, attempt retention, and the uniform expired/unknown/purged-attempt response. Implementation must preserve them and must not restore a code-in-URL flow or add another error contract.
- The four pilot games and IDs are approved. Validate permitted Steam API accessibility and per-source guide rights before live integration; those checks do not authorize substituting a different pilot or reusing content.
- Approve any production dependencies, hosted services/storage location, budget or scope changes, and implementation start/milestones per `AGENTS.md`.

- Explicitly approve any API-key creation, external-account connection, or live Steam/OpenID request. Mocked Phase 1 work does not authorize these actions.

The MVP has no separate account or Steam disconnect operation. Warn about pending changes at logout. Revoke only the current session when possible, clear the local token and reconstructible personal cache, and keep preferences and protected pending operations. Offline logout does not confirm remote revocation. Never replay pending changes under a different UUID, even after recreation with the same SteamID. Account deletion disables the account, revokes all sessions, stops further processing, and follows the deletion policy above. Empirical API/source checks are pre-integration gates, not prerequisites for starting mocked Phase 1. No API key, external account, or guide source was accessed as part of this documentation update.

## Future product proposals

**Status:** Proposed from product discovery on 2026-12-14; not approved as a blanket implementation plan. The four-game support boundary, complete accessible Library, supported-only Tracking List, user-triggered Steam sync policy, server-authoritative manual guide-progress contract, separate 90-day history/account-lifetime idempotency retention, and deletion policy are approved in revised ADR-004/005/006/007. T01–T09 supersede conflicting older proposals. The following sequence is advisory. This section does not authorize external access.

### Decision gate — before expanding the MVP

Resolve remaining MVP-versus-future scope; DLC data completeness; guide publication/review states; measured storage capacity, alert thresholds, and ingress controls for account-lifetime idempotency records; source rights, operating costs, privacy, and generation/notification policies. Mandatory authentication is approved, but its implementation remains mocked-only until separate live-integration approval.

- **Guide generation and maintenance** — Only after separate approval of source access/rights, cost, review, and publication workflow: add demand-aware, deduplicated generation jobs; use the updated priority (unlocked state, rarity/difficulty, collective demand, arrival); publish only evidence-supported steps, mark incomplete coverage clearly, and never publish an empty or speculative guide. Add selective source monitoring as a review trigger, never an automatic replacement.
- **Community validation and ratings** — Add per-step validation/report states and review thresholds, suggestion intake, and game difficulty estimates/community ratings only after moderation, evidence, Steam-completion weighting, rating aggregation, sample-size, privacy, and abuse policies are defined. Reputation remains deferred.
- **Future recognition** — T11 personal distinctions without XP or streaks. Keep essential functionality free.
- **Business model and later possibilities** — Revisit optional paid cosmetics and voluntary support only after approval of payment/legal/operational requirements. Public profiles/social, discovery, push notifications, ads, and per-game levels remain deferred or excluded as specified under T10–T12; do not infer approval from this proposal.

Each phase needs explicit acceptance criteria, tests, privacy/source-rights review where relevant, and any required human scope/architecture approval before implementation. This proposal prioritizes the Library/Tracking List and core achievement loop before cost-sensitive generation and community/reward systems; exact release boundaries remain unresolved.
