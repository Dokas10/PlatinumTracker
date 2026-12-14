# Platinum Tracker — Agent Working Agreement

## Project status

Platinum Tracker is under active development.

Read `PROJECT_SPEC.md`, `ROADMAP.md`, and relevant Architecture Decision Records (ADRs) before starting project work.

Treat accepted ADRs as authoritative architectural decisions. Do not contradict or silently change them.

The current implementation includes:
- Android application using Kotlin and Jetpack Compose.
- FastAPI backend with SQLite persistence.
- Synthetic game and achievement catalog fixtures for the four pilot games.
- Android/backend API integration.

Do not assume that planned features or integrations are already implemented. Check the actual codebase before making changes.

## Product invariants

- Android is the first and only MVP platform; Steam is the first and only game platform.
- The four pilot games are Portal 2 (620), Stardew Valley (413150), Hades (1145360), and Terraria (105600).
- Guides are curated, structured, and English for the MVP.
- Every guide retains traceable source metadata.
- Never fabricate achievement instructions, unlock conditions, citations, or verification.
- Never copy substantial third-party content without permission.
- Respect source terms, copyright, robots/access restrictions, and API policies.
- Steam credentials and API keys remain server-side.
- Never ask for or store a user's Steam password.
- Automatic sync means app-open sync plus best-effort periodic WorkManager sync, not real-time guarantees.
- Synthetic fixture data must always be clearly distinguishable from real Steam data.
- Steam-observed achievement state and manual user progress must remain separate.
- Automatic sync must be explicit opt-in, disabled by default, and revocable.
- Phase 1 development uses mocked Steam/OpenID responses only.
- Explicit human approval is required before creating API keys, connecting external accounts, or making any live Steam/OpenID request.
- Human approval is required for architecture changes, new production dependencies, scope changes, and external integrations.
- Never introduce production URLs, credentials, or external services without approval.

## Agent collaboration

- The parent Codex session acts as Project Orchestrator unless the human assigns another coordinator.
- Use specialist agents for bounded work.
- Default to no more than three concurrent agents.
- Parallelize only independent tasks.
- Do not let two write-capable agents edit the same files or module simultaneously.
- Every implementation task must have an owner, scope, acceptance criteria, and expected tests.
- Agents report changed files, commands run, test results, assumptions, and unresolved issues.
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
- Use Coroutines/Flow, Room for local persistence, and WorkManager for best-effort background sync.
- Keep Retrofit and Room access behind repository boundaries.
- Preserve the existing manual dependency injection approach unless an approved decision changes it.
- Avoid circular dependencies and premature modularization.
- Do not introduce a new module or dependency without explaining the need and obtaining human approval.
- Follow existing Material 3 and Compose conventions.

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
- Distinguish Steam-confirmed state from manual user state.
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
- Maintain the configured code coverage requirements.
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