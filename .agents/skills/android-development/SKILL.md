---
name: android-development
description: Use when implementing, debugging, testing, or reviewing Android functionality in Platinum Tracker.
---

# Android Development

## Before starting
1. Read `AGENTS.md`, `PROJECT_SPEC.md`, `ROADMAP.md`, and relevant accepted ADRs.
2. Inspect the existing implementation before proposing or making changes.
3. Check `git status --short --branch`.
4. Follow the `git-pull-request` skill whenever modifying tracked project files.
5. Confirm the assigned scope and coordinate before changing shared API contracts.

## Project conventions
- Work within the existing `android/` project and `:app` module unless explicitly approved otherwise.
- Use Kotlin, Jetpack Compose, Material 3, MVVM, StateFlow, coroutines, Room, and Retrofit consistently with the existing codebase.
- Preserve the current manual dependency-injection approach.
- Do not introduce new modules, frameworks, or dependencies without human approval.
- Keep UI rendering in Compose screens and state/business coordination in ViewModels and repositories.
- Keep network and local persistence access behind existing repository boundaries.

## Product and data rules
- Android is the only MVP platform; Steam is the only MVP game platform.
- Keep manual achievement progress separate from Steam-observed achievement state.
- Manual tracking must not require Steam authentication.
- Clearly identify synthetic fixture/sample data.
- Never present fixtures as live Steam data.
- Do not implement live Steam/OpenID calls or embed secrets in Android without explicit human approval.
- Follow accepted API contracts and ADRs.

## Implementation
- Model screen states explicitly: loading, success, empty, and error where applicable.
- Expose observable UI state through StateFlow.
- Collect state lifecycle-aware in Compose.
- Handle coroutine cancellation correctly; never swallow CancellationException.
- Keep ViewModels testable.
- Use Room migrations for schema changes. Never destructive-reset user data to bypass migrations.
- Maintain accessibility: meaningful semantics, sufficient contrast, text scaling, and touch targets of at least 48dp.

## Tests and verification
- Add or update unit tests for ViewModels, repositories, state transitions, and error handling.
- Add Room instrumentation tests for persistence or migration changes when relevant.
- Run relevant Android unit tests and build tasks.
- Run instrumentation tests when relevant and an emulator/device is available.
- Inspect `git diff --check`, the final diff, and working-tree status.
- Never weaken tests, coverage, lint, or CI requirements to obtain passing results.

## Completion report
Report:
- Changed files and implemented behavior.
- Tests/build commands executed and actual results.
- API coordination requirements.
- Assumptions, limitations, and unresolved issues.

Never claim checks passed unless they were actually executed and confirmed.
