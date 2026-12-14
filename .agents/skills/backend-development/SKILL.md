---
name: backend-development
description: Use when implementing, debugging, testing, or reviewing the Platinum Tracker Python backend.
---

# Backend Development

## Before starting
1. Read `AGENTS.md`, `PROJECT_SPEC.md`, `ROADMAP.md`, and relevant accepted ADRs.
2. Inspect the existing backend structure, implementation, migrations, and tests.
3. Check `git status --short --branch`.
4. Follow the `git-pull-request` skill whenever modifying tracked project files.
5. Confirm the assigned scope and coordinate API contract changes before implementation.

## Project conventions
- Work within the existing `backend/` project.
- Use Python, FastAPI, Pydantic, pytest, and the existing service/repository architecture.
- Preserve the existing SQLite migration approach.
- Keep schema choices portable to PostgreSQL where practical.
- Keep route handlers thin: business rules belong in services and persistence belongs in repositories.
- Avoid unnecessary abstractions, frameworks, dependencies, or architectural rewrites.

## Product and security rules
- Use synthetic fixtures or mocked provider responses for Phase 1.
- Never make live Steam Web API or Steam OpenID requests without explicit human approval.
- Keep API keys, tokens, and secrets server-side.
- Never log secrets or return them in API responses.
- Enforce authentication and per-user authorization on protected endpoints.
- Do not trust client-supplied user identifiers as proof of identity.
- Keep manual achievement progress separate from Steam-observed achievement state.
- Clearly identify synthetic fixture data.
- Follow accepted ADRs for authentication, sessions, sync, persistence, privacy, and operations.
- Preserve existing API semantics and coordinate contract changes with Android.

## API and persistence
- Use explicit request and response models.
- Maintain stable error response semantics.
- Validate input at API boundaries.
- Use parameterized database operations.
- Use transactions where multiple writes must succeed or fail together.
- Add ordered migrations following existing project conventions.
- Preserve data integrity with primary keys, foreign keys, uniqueness, and appropriate constraints.
- Apply timeouts, retries, rate limits, and idempotency according to accepted ADRs.
- Never expose internal exception details to clients.

## Tests and verification
- Add or update pytest coverage for:
  - Successful responses.
  - Validation errors.
  - Missing resources.
  - Authorization.
  - Persistence constraints.
  - Relevant failure paths.
- Test migrations, rollback, and idempotency when applicable.
- Use mocks and fixtures for external providers.
- Tests must never depend on live Steam services.
- Run the relevant pytest suite and report exact commands and results.
- Inspect `git diff --check`, the final diff, and working-tree status.
- Never weaken tests, CI checks, security controls, or coverage requirements.

## Completion report
Report:
- Changed files and endpoint/schema behavior.
- Tests executed and actual results.
- API contract implications for Android.
- Security and privacy considerations.
- Assumptions and unresolved issues.

Never claim checks passed unless they were actually executed and confirmed.
