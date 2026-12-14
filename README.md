# Platinum Tracker — Planning Starter

This starter contains the initial product specification, agent working agreement, roadmap, and Codex multi-agent configuration. It intentionally contains no application implementation.

## Documents
- `PROJECT_SPEC.md` — product and initial technical specification.
- `AGENTS.md` — repository-wide agent rules.
- `ROADMAP.md` — phased delivery plan.
- `.codex/config.toml` — project-scoped Codex multi-agent configuration.
- `.codex/agents/*.toml` — specialist agent definitions.
- `docs/decisions/ADR-*.md` — accepted MVP architecture decision records.
- `docs/phase0-validation-checklist.md` — local callback, pending Steam API, and guide-rights checks for the pilot games.

## Getting started
1. Extract this archive into a new project folder.
2. Open the folder as a workspace in Codex CLI.
3. Review all documents before trusting project configuration.
4. Ensure the project is trusted so project-scoped `.codex/config.toml` can load.
5. Start Codex and ask it to review the planning documents only.

Suggested first prompt:

> Read AGENTS.md, PROJECT_SPEC.md, ROADMAP.md, and all custom agent definitions. We are in planning-only mode. Do not create source code, install dependencies, provision services, or access external accounts. Act as Project Orchestrator. Identify contradictions, verify Steam integration assumptions against current official documentation, produce architecture decisions and open questions, and wait for my approval.

## Notes
- Agent files omit a fixed model and inherit the model selected in the parent session.
- Multi-agent use consumes additional model usage; concurrency is limited to three.
- The parent Codex session acts as orchestrator; the six custom agents are specialists.
- Developer roles have workspace-write capability, but repository instructions prohibit implementation until human approval.
- Keep Codex's normal approval and sandbox settings; do not disable approvals for convenience.
