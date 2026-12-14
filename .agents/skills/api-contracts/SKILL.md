---
name: api-contracts
description: Use when designing, changing, implementing, or reviewing API endpoints and data contracts shared by the Platinum Tracker Android app and backend.
---

# API Contracts

## Before starting
1. Read `AGENTS.md`, `PROJECT_SPEC.md`, `ROADMAP.md`, and relevant accepted ADRs, especially the API contract ADR.
2. Inspect existing FastAPI routes/models and Android Retrofit interfaces/DTOs.
3. Check `git status --short --branch`.
4. Follow the `git-pull-request` skill whenever modifying tracked project files.
5. Identify every affected client, endpoint, model, test, and documentation location.

## Contract ownership and coordination
- Treat the backend API and Android client as two sides of one explicit contract.
- Coordinate shared contract changes before implementation.
- Never silently change endpoint paths, HTTP methods, authentication requirements, field names, nullability, enum values, ordering, or error semantics.
- Follow accepted ADRs.
- If a proposed change conflicts with an accepted ADR, stop and present the conflict and options for human decision.
- Update relevant API documentation and tests when a contract changes.

## Contract design
For every endpoint, define:
- HTTP method and exact path.
- Authentication and authorization requirements.
- Request parameters and body, including types and validation.
- Response schema, field types, nullability, and ordering guarantees.
- Relevant HTTP status codes and error response structures.
- Pagination, filtering, sorting, and idempotency behavior where applicable.
- Data provenance and freshness.
- Whether data is synthetic, cached, or externally observed.

Prefer explicit, typed, predictable schemas.

Use additive, backward-compatible changes where possible. If breaking changes are unavoidable, explain migration requirements and obtain approval.

## Android/backend consistency
- Backend: use Pydantic request/response models and explicit route declarations.
- Android: use matching Kotlin DTOs and Retrofit declarations.
- Ensure identifiers have consistent meaning and representation.
- Keep timestamps, numeric formats, enum values, and empty-versus-null semantics consistent.
- Do not let Android fabricate defaults that change the meaning of backend data.
- Test representative success, empty, malformed, unauthorized, and not-found cases where appropriate.

## Platinum Tracker invariants
- Keep public catalog data separate from authenticated user-specific progress.
- Preserve the distinction between the public achievement-definition catalog and the authenticated achievement/progress endpoint.
- Keep manual progress separate from Steam-observed progress.
- Mark synthetic fixture data explicitly.
- Never label synthetic data as live Steam data.
- Do not add live Steam/OpenID behavior, credentials, or external integrations without explicit human approval.
- Preserve privacy and per-user authorization boundaries.

## Validation checklist
Before considering a contract change complete:
1. Compare backend models/routes with Android DTOs/Retrofit definitions.
2. Verify required versus optional fields.
3. Verify nullable versus non-nullable fields.
4. Verify status codes and error handling on both sides.
5. Add backend HTTP/contract tests.
6. Add Android serialization, repository, or ViewModel tests where relevant.
7. Update API documentation and relevant project docs/ADRs when required.
8. Run relevant backend and Android checks.
9. Inspect the final diff for unrelated or accidental contract changes.

## Completion report
Summarize:
- Contract changes.
- Compatibility impact.
- Affected endpoints and clients.
- Tests executed and actual results.
- Documentation updated.
- Unresolved coordination or migration work.

Never claim cross-client compatibility without checking both implementations.
