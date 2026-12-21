# Platinum Tracker — Agent Working Agreement

## Project status
Platinum Tracker is under active development. The current foundation includes an Android app using Kotlin and Jetpack Compose, a FastAPI backend with SQLite persistence, fixture-backed game and achievement catalogs for the four pilot games, and Android/backend API integration. M1 local HTTPS and M2 backend mock authentication are merged. M3 backend deletion merged into `master` in [PR #8](https://github.com/Dokas10/PlatinumTracker/pull/8) at `4834954`. Android authentication remains pending. See `PROJECT_SPEC.md` for implementation evidence. Do not assume planned features or integrations are implemented; check the actual codebase.

Read `PROJECT_SPEC.md`, `ROADMAP.md`, and relevant Architecture Decision Records (ADRs) before starting project work. Treat accepted ADRs as authoritative; do not contradict or silently change them. **Do not implement application features unless the human explicitly approves the implementation task.**

## Product invariants

Apply [approved T01–T09](PRODUCT_VISION.md#6-approved-technical-decisions) alongside the revised ADRs. First sign-in requires connectivity. T06 permits offline use until local session expiry. Confirmed deletion clears local data and pending operations. Preserve the distinct `503 deletion_incomplete` session and queue cleanup.

- Android is the first and only MVP platform; Steam is the first and only game platform.
- Import the complete accessible Steam Library. Initially, only Portal 2 (620), Stardew Valley (413150), Hades (1145360), and Terraria (105600) support achievements and achievement guides.
- Only owned supported games may be tracked. Other Library entries remain visible as `Not yet supported` without achievement sync or guides. T01 permits one membership per account/game, at most five active across devices, plus paused and archived states. An active or paused journey requires at least one historical Steam-verified 100% milestone for that account and game to enter the archive, regardless of current percentage. New achievements never reactivate an archive. Preserve progress on removal.
- Guides are curated, structured, and English for the MVP.
- Every guide retains traceable source metadata.
- Never fabricate achievement instructions, unlock conditions, citations, or verification.
- Never copy substantial third-party content without permission.
- Respect source terms, copyright, robots/access restrictions, and API policies.
- Steam credentials and API keys remain server-side.
- Never ask for or store a user's Steam password.
- Refresh the complete accessible Library at app open, with achievements only for active supported games. Request one game's achievements on addition or reactivation, or manual refresh in any tracked state. Recheck eligibility before each dispatch. Account deletion overrides all in-flight results. No periodic or background Steam sync.
- `guide_step_progress` is server-authoritative. Automatically deliver queued changes only in the foreground on reconnect or online reopen with a validated session for the original account. Never trigger Steam calls.
- Keep `steam_achievement_state`, `manual_achievement_state`, and `guide_step_progress` separate. Steam synchronization must never overwrite the latter two; changes to `manual_achievement_state` must not modify either of the other states.
- Retain detailed guide-progress operation history for 90 days; retain minimal idempotency records for each accepted operation for the account's lifetime, replaying the original result after history expiry and deleting both record classes on account deletion.
- Account deletion disables the account and revokes all sessions before deleting its verified completion history, account/session records, `manual_achievement_state`, `guide_step_progress`, detailed guide-progress operation history, guide-progress idempotency records, and server-side pending guide-progress operations. These deletions must complete before returning `204` or `202`; a `202` may represent remaining Steam-derived cleanup only. If mandatory synchronous deletion fails after deactivation and session revocation, persist a durable pending deletion operation and return `503 deletion_incomplete`. Keep the account disabled, reject account-scoped operations, and automatically retry idempotently, including after server restarts. Remove the pending operation when mandatory cleanup completes. Never persist a `deleted` account state or retain authentication tombstones, revoked-session hashes, or other identifying authentication records after successful deletion. Unknown, expired, or revoked tokens return `401 invalid_session`; Android ends the local session without inferring deletion and suspends pending operations until validated reauthentication to the same original account (T06).
- Account-deletion initiation atomically disables the account, revokes all active sessions, and creates the unique pending deletion operation. A confirmed transaction failure rolls back all three effects, starts no cleanup, and returns `503 deletion_not_started`; the client may safely retry. If commit outcome is uncertain, reconcile persisted state first: `active` plus no operation is normal and means the transaction did not start, so a new deletion attempt may be considered; `deleting` plus an operation means it committed and the existing operation must be reused; `deleting` plus no operation is inconsistent under Decision 24 and must fail closed; account and operation both absent means deletion is complete. If state cannot be determined, return the applicable existing uncertainty response: `503 deletion_status_unknown` for the initial transaction and `503 deletion_finalization_unknown` for finalization. Never start a duplicate operation, run cleanup without confirming durable state, or claim deletion started/completed while state is unknown. A confirmed initial rollback returns `503 deletion_not_started`; `503 deletion_incomplete` applies only after deletion has started and mandatory cleanup fails. Never return success without confirmation, recreate the user, or reactivate the account.
- An account with `status='active'` and no pending deletion operation is normal; a new deletion request may start the approved atomic transaction. An account with `status='deleting'` but no pending operation is inconsistent under Decisions 24–25: fail closed, preserve its status, never reactivate it, recreate the operation, or perform destructive cleanup; emit only a sanitized operational error and require explicit reconciliation. Use the existing generic server-error behavior, not a new deletion-specific HTTP status or error code. Android handles it as a generic server error: do not infer deletion, terminate the current session, automatically retry, or initiate another deletion request; require explicit reconciliation before proceeding.
- Use the approved SQLite persistence model: `users`, `app_sessions`, and `pending_account_deletions`, with UTC epoch-millisecond timestamps, UUID text identifiers, identity/status CHECK constraints, foreign keys/cascades, unique constraints and due-work indexes, `leased`/`retry_wait` states, retry metadata, and lease fencing via `lease_generation`. Final cleanup removes all account-owned rows and the pending operation atomically. `deletion_worker_health` is optional if equivalent process heartbeat exists. No external queue or new dependency is authorized.
- Apply Equal Jitter from the very first retry: initial backoff interval 30 seconds, randomly selected actual first delay 15–30 seconds; double the interval after each failure, cap at one hour, and retry indefinitely. Scan at startup and poll every 30 seconds. Use a five-minute worker lease renewed every minute; lease expiry enables crash recovery. A stale worker must never finalize after losing its lease. Cleanup is idempotent, never reactivates the account, and removes the pending operation and all identifying authentication records on success.
- Decisions 49–52 require counting each expired lease once, failing closed on account/operation mismatches, invalidating mock attempts at both deletion commits, and removing all session hashes at the initial commit. Recovery uses only the durable operation. Never restore sessions.
- Account-deletion monitoring uses structured backend logs, metrics, and worker heartbeat. Warning: pending age >15 minutes, ≥3 consecutive cleanup failures, due work unclaimed >60 seconds after eligibility, or expired lease unrecovered >60 seconds. Page: pending age >1 hour, ≥5 consecutive failures, no worker heartbeat/poll >2 minutes, due work unclaimed >5 minutes after eligibility, or the same operation has ≥2 lease expirations within 15 minutes. Never log tokens, Steam IDs, token hashes, account identifiers, or sensitive raw exception data. External alert-delivery provider is not selected or authorized; no queue, service, or new dependency is allowed.
- Phase 1A authentication exchange uses HTTPS locally and in every environment. Use an individual developer CA, a backend certificate with IP SAN `10.0.2.2`, Uvicorn native TLS, and Android debug-only CA trust. Keep hostname/IP verification enabled and disable all cleartext traffic; do not add an insecure fallback. Production certificates and hosting are separate concerns.
- The approved Windows development certificate workflow uses mkcert via Chocolatey: `mkcert -install`, issue the `10.0.2.2` backend certificate, copy only the public CA certificate to the ignored Android debug resource, configure debug Network Security Configuration, and run Uvicorn with native TLS. Renew leaf certificates under the existing CA; if the CA changes, update local debug trust. Keep CA and backend private keys on the developer's machine; never share or commit them.
- Do not add a periodic or scheduled Steam sync, background-sync consent setting, or Steam WorkManager job.
- Phase 1 development starts with mocked Steam/OpenID responses only.
- Mock authentication uses `identity_source: "mock"`, a synthetic `mock_subject`, and `steamid64: null`; never present it as a real Steam account or fabricate a SteamID64. Login attempts are valid for 10 minutes from creation; expired records are retained for 24 hours after expiry and then purged, without extending validity. Under Decision 29, retained-expired, unknown, and purged attempts all return the same HTTP `410 Gone` response with `error.code: "login_attempt_expired"` and the existing message; do not reveal whether the attempt existed or was purged, introduce another code, or use `401 invalid_session`. Android abandons the attempt and starts a new one without clearing an existing authenticated session. Expired attempts cannot be authorized, completed, or exchanged. Handoffs expire after 2 minutes, and authenticated sessions expire after 30 days. The callback contains only a non-authorizing `attempt_id` or is bare; no authentication credential may appear in a URL. Android submits `attempt_id` and the PKCE verifier over verified HTTPS, the backend validates the attempt and atomically consumes the handoff, and the access token is returned only in the HTTPS response body. Store only SHA-256 state hashes and PKCE challenges, never the verifier. Authentication exchange uses HTTPS in every environment, including local development with a trusted development certificate and Android trust configuration; no HTTP fallback is allowed. A real Steam identity or live Steam/OpenID request requires separate human approval.
- Authentication is mandatory before first launch access; no guest mode exists in the MVP. Gate all application functionality behind an authenticated session. Phase 1 uses mocked authentication only; this requirement does not authorize live Steam/OpenID requests.
- Explicit human approval is required before creating API keys, connecting external accounts, or making any live Steam/OpenID request.
- Human approval is required for architecture changes, new production dependencies, scope changes, external integrations, and merges to `master`.
- Never introduce production URLs, credentials, or external services without approval.

## Agent collaboration

- The parent Codex session acts as Project Orchestrator unless the human assigns another coordinator.
- Use specialist agents for bounded work.
- Default to no more than three concurrent agents.
- Parallelize only independent tasks.
- Do not let two write-capable agents edit the same files or module simultaneously.
- Every implementation task must have an owner, scope, acceptance criteria, and expected tests.
- Agents report changed files, commands run, test results, assumptions, and unresolved issues.
- Agents do not merge to `master`; orchestrator integrates and human approves.
- Architect agents define or review architecture; they should not implement application code unless explicitly assigned.
- QA agents independently review implementations and must not silently modify the implementation they are reviewing.
- Agents must never claim that a commit, push, or PR succeeded without confirmation from the corresponding command.

## Git and Pull Request workflow

### Branching

- Keep `master` as the target branch. Do not rename it to `main`.
- Never commit directly to `master`.
- Every task that changes tracked files must use a dedicated branch.
- Use these branch prefixes:
  - `feature/` — new functionality.
  - `fix/` — bug fixes.
  - `refactor/` — internal restructuring.
  - `docs/` — documentation changes.
  - `test/` — test-only changes.
  - `chore/` — tooling and maintenance.
- Create task branches from the latest available `origin/master`.
- Use one branch and one PR per coherent task.

### Collaboration on branches

- Independent tasks must use separate branches.
- Agents collaborating on the same task must share one branch and coordinate file ownership.
- Avoid parallel edits to the same files.
- Do not merge branches or overwrite another agent's uncommitted work.
- Before modifying files, inspect the current Git status and branch.
- If the working tree contains unrelated changes, do not discard, reset, clean, or stash them automatically. Stop and report the situation.

### Pull Requests

- Every task that changes tracked files must be submitted through a PR targeting `master`.
- Include a clear summary, motivation, implementation details, and test results.
- Keep PRs focused and avoid unrelated changes.
- Update the relevant documentation when behavior, architecture, API contracts, or project scope changes.
- Do not merge PRs automatically.
- Agents must never merge PRs.
- The human is the sole final reviewer and merge decision-maker.
- QA review is required before requesting the human's final review.
- GitHub Copilot code review must be requested or triggered according to the repository Ruleset.
- Review Copilot findings and address valid issues before requesting final human review.
- Do not dismiss or bypass review findings without a documented technical reason.
- All required GitHub Actions status checks and repository Ruleset requirements must pass before merging.
- Never bypass branch protection, required reviews, status checks, or code coverage requirements.
- Do not require approval from a second human reviewer.

### Remote and GitHub limitations

- Verify that the remote repository is accessible before starting work that requires pushing or creating a PR.
- If GitHub access, authentication, push, or PR creation is unavailable, stop before claiming completion.
- Never claim a PR exists unless its creation has been confirmed.
- If blocked, preserve local work and report the exact blocker and current branch/commit.

## Technical conventions

### Android
- Use Kotlin and Jetpack Compose.
- Preserve the existing MVVM architecture and unidirectional data flow.
- Prefer ViewModel + StateFlow for screen state.
- Keep UI, domain logic, and data access appropriately separated.
- Use Coroutines/Flow and Room for local persistence.
- WorkManager may be considered only for explicitly approved non-Steam queued work; never use it for Steam synchronization.
- Keep Retrofit and Room access behind repository boundaries.
- Preserve the existing manual dependency injection approach unless an approved decision changes it.
- Follow existing Material 3 and Compose conventions.
- Avoid circular dependencies and premature modularization.
- Do not introduce a new module or dependency without explaining the need and obtaining human approval.

### Backend

- Use Python and FastAPI.
- Use typed request/response models.
- Maintain clear service and repository boundaries.
- Keep Steam API calls behind an integration adapter.
- Keep secrets in environment variables or a secret manager, never in source control.
- Design persistence for SQLite locally and PostgreSQL-compatible deployment later.
- Use timeouts, bounded retries, caching, and rate limiting according to the accepted ADRs.
- Preserve existing API contracts unless an approved change explicitly requires modification.

### API contracts

- Keep Android and backend models consistent with the documented API contract.
- Treat accepted API decisions and ADRs as authoritative.
- Prefer additive API changes when possible.
- Do not silently change existing endpoint behavior, authentication requirements, or response semantics.
- Add or update backend and Android tests when contracts change.

### Guides and data

- Use Steam App ID and achievement API name as stable external identifiers.
- Preserve source URL, source name/type, attribution, access date, verification date, and usage/permission notes.
- Editorial states: `draft`, `needs_review`, `verified`, `deprecated`.
- Keep `steam_achievement_state`, `manual_achievement_state`, and `guide_step_progress` independent.
- Distinguish Steam-confirmed `steam_achievement_state` from user-entered `manual_achievement_state` and guide-scoped `guide_step_progress`.
- Unknown missable status stays unknown.
- AI-generated content is not verified without review.

## Security and privacy

- Never commit API keys, passwords, session secrets, or private user data.
- Never embed Steam Web API keys in Android resources, BuildConfig, or APK assets.
- Never log secrets or unnecessary personal data.
- Validate Steam OpenID server-side.
- Enforce ownership checks on user-specific endpoints.
- Never bypass paywalls, login walls, anti-bot systems, or source restrictions.
- Follow the privacy, authentication, session, and deletion requirements documented in the accepted ADRs.

## Testing and quality

- Add or update tests for every meaningful behavior change.
- Run the relevant tests before requesting review.
- Backend changes should run the relevant pytest suite.
- Android changes should run relevant unit tests and the appropriate Gradle build.
- API contract changes should be verified on both backend and Android.
- Do not claim tests passed unless the commands completed successfully.
- If tests cannot run, report why and identify what remains unverified.
- Avoid unrelated refactoring while implementing a feature.

## Continuous integration

- Follow the repository's GitHub Ruleset for all PRs targeting `master`.
- Required CI checks must pass before merging.
- Require `Backend tests and coverage` on PRs into `master`. Run the full backend suite with branch measurement and enforce Decisions 45–48 using `backend/scripts/check_coverage.py`. Lines and combined coverage must each reach 95%, branches 90%. Cover critical security behavior regardless of percentages. Never add artificial exclusions.
- Do not weaken, disable, or bypass coverage checks to make a PR pass.
- If a CI check fails, investigate and fix the underlying issue.
- If a failure is unrelated to the current changes, document the evidence and report it to the human.
- Do not claim CI validation succeeded unless the GitHub checks confirm it.

## Definition of done

1. Acceptance criteria met.
2. Relevant tests added or updated.
3. Relevant tests and build checks run, or the reason they could not run is stated.
4. No unrelated files changed.
5. Documentation updated when contracts, architecture, or behavior change.
6. Changes committed and pushed to a dedicated branch.
7. Pull Request created targeting `master`, or the exact blocker reported.
8. QA review completed.
9. Assumptions, limitations, and remaining risks reported.
10. Human approval obtained where required.

## Human approval boundaries

Explicit human approval is required before:

- Changing accepted architectural decisions.
- Introducing new production dependencies.
- Changing MVP scope or supported platforms.
- Creating Steam API keys.
- Connecting external accounts.
- Making live Steam/OpenID requests.
- Provisioning cloud infrastructure or paid services.
- Changing authentication, privacy, or data deletion policies.

These restrictions remain in effect even when implementation work has otherwise been approved.

## Token efficiency

- Read only files and documentation sections relevant to the current task.
- Avoid repeated repository-wide exploration.
- Reuse previously validated decisions and evidence.
- Delegate only when independent expertise or review is necessary.
- Provide minimal, task-specific context to subagents.
- Prefer targeted tests during development and full suites at milestone boundaries.
- Avoid verbose narration and repeated summaries.
- Report changed files, validation results, blockers and outstanding risks.
- Limit routine reports to 15 lines.
- Never reduce security or correctness requirements to save tokens.