# Platinum Tracker — Agent Working Agreement

## Project status
Planning-only starter repository. The initial task is specification review and planning. **Do not implement the application until the human explicitly approves implementation.**

Read `PROJECT_SPEC.md` and `ROADMAP.md` before project work.

## Product invariants
- Android is the first and only MVP platform; Steam is the first and only game platform.
- Guides are curated, structured, and English for the MVP.
- Every guide retains traceable source metadata.
- Never fabricate achievement instructions, unlock conditions, citations, or verification.
- Never copy substantial third-party content without permission.
- Respect source terms, copyright, robots/access restrictions, and API policies.
- Steam credentials and API keys remain server-side.
- Never ask for or store a user's Steam password.
- Automatic sync means app-open sync plus best-effort periodic WorkManager sync, not real-time guarantees.
- Phase 1 development starts with mocked Steam/OpenID responses only. Explicit human approval is required before creating API keys, connecting external accounts, or making any live Steam/OpenID request.
- Human approval is required for architecture changes, new production dependencies, scope changes, and merges to main.

## Agent collaboration
- Parent Codex session acts as Project Orchestrator unless human assigns another coordinator.
- Use specialist agents for bounded work; default to no more than three concurrent agents.
- Parallelize only independent tasks.
- Do not let two write-capable agents edit the same files/module simultaneously.
- Every implementation task needs an owner, scope, acceptance criteria, and expected tests.
- Agents report changed files, commands run, test results, assumptions, and unresolved issues.
- Agents do not merge to main; orchestrator integrates and human approves.

## Technical conventions

### Android
- Kotlin and Jetpack Compose.
- Prefer unidirectional data flow and ViewModel + StateFlow.
- Separate UI, domain logic, and data access.
- Use Coroutines/Flow, Room for offline cache, WorkManager for best-effort background sync.
- Avoid circular dependencies and premature modularization.
- Do not add dependencies without explaining the need and obtaining human approval.

### Backend
- Python and FastAPI.
- Use typed request/response models and explicit service/repository boundaries.
- Keep Steam API calls behind an integration adapter.
- Keep secrets in environment variables or a secret manager, never in source control.
- Design persistence for SQLite locally and PostgreSQL-compatible deployment later.
- Use timeouts, bounded retries, caching, and rate limiting.

### Guides and data
- Use Steam App ID and achievement API name as stable external identifiers.
- Preserve source URL, source name/type, attribution, access date, verification date, and usage/permission notes.
- Editorial states: draft, needs_review, verified, deprecated.
- Distinguish Steam-confirmed state from manual user state.
- Unknown missable status stays unknown.
- AI-generated content is not verified without review.

## Security and privacy
- Never commit API keys, passwords, session secrets, or private user data.
- Never embed Steam Web API keys in Android resources, BuildConfig, or APK assets.
- Never log secrets or unnecessary personal data.
- Validate Steam OpenID server-side.
- Enforce ownership checks on user-specific endpoints.
- Do not bypass paywalls, login walls, anti-bot systems, or source restrictions.

## Definition of done
1. Acceptance criteria met.
2. Relevant tests added/updated.
3. Relevant tests/build checks run, or reason stated.
4. No unrelated files changed.
5. Documentation updated when contracts/behavior change.
6. Assumptions, limitations, and remaining risks reported.
7. Human approval obtained where required.

## Planning-only guardrail
Until implementation is explicitly approved:
- Do not create Android/backend source code.
- Do not install dependencies or provision cloud services.
- Do not create API keys or connect external accounts.
- Do not make live Steam/OpenID requests. These require explicit, separate human approval, even after implementation is approved.
- Do not scrape/download third-party guide content.
- You may inspect documentation, refine specs, create diagrams, identify risks, and propose decisions.
