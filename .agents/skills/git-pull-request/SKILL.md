---
name: git-pull-request
description: Use when creating branches, modifying tracked project files, committing changes, pushing branches, creating pull requests, or reviewing GitHub CI results in the Platinum Tracker repository.
---

# Git and Pull Request Workflow

## Purpose

Follow the repository's GitHub workflow for every task that modifies tracked files.

`AGENTS.md` is the authoritative source for project-wide Git rules. This skill defines the operational workflow.

## 1. Before starting

1. Read `AGENTS.md`.
2. Inspect the current Git branch and working tree.
3. Check whether the task has an existing branch or PR.
4. Verify that the GitHub remote is accessible when remote operations are required.
5. Identify the assigned task scope and files.

Commands:

```bash
git status --short --branch
git branch --show-current
git remote -v
```

Never discard, reset, clean, or stash existing changes automatically.

If unrelated uncommitted changes exist, stop and report them before proceeding.

## 2. Create a task branch

Use the appropriate prefix:

- `feature/` — new functionality.
- `fix/` — bug fixes.
- `refactor/` — internal restructuring.
- `docs/` — documentation.
- `test/` — tests.
- `chore/` — maintenance and tooling.

Start from the latest available `origin/master`.

```bash
git fetch origin
git switch master
git pull --ff-only origin master
git switch -c <prefix>/<short-description>
```

Never commit directly to `master`.

If another agent is already working on the same task, coordinate and use the existing task branch instead of creating another branch.

## 3. Implement and validate

1. Modify only files within the assigned scope.
2. Follow the relevant project conventions and accepted ADRs.
3. Add or update relevant tests.
4. Run the appropriate tests and build checks.
5. Inspect the final diff.

Commands:

```bash
git diff --check
git status --short
git diff
```

Do not include unrelated changes in the commit.

Never weaken tests, CI checks, or coverage requirements to make a PR pass.

## 4. Commit changes

Use clear, descriptive commit messages.

Examples:

```text
feat(android): add manual achievement tracking
fix(backend): handle missing catalog entries
test(android): add achievement repository tests
docs: update project roadmap
chore: configure GitHub Actions
```

Before committing, verify the staged changes:

```bash
git diff --cached
```

Commit only files belonging to the assigned task.

## 5. Push and create a Pull Request

Push the task branch:

```bash
git push -u origin HEAD
```

Create a PR targeting `master`.

The PR description must include:

- Summary of changes.
- Motivation and scope.
- Relevant implementation details.
- Tests and build checks executed.
- Known limitations or unresolved issues.

Keep each PR focused on one coherent task.

Never claim that a PR was created without confirmation from GitHub.

If GitHub access or authentication fails, preserve the local branch and report the exact blocker.

## 6. Review and CI

After creating the PR:

1. Ensure GitHub Copilot code review is requested or triggered according to repository settings.
2. Review Copilot findings.
3. Address valid findings.
4. Wait for required GitHub Actions checks.
5. Verify all required status checks pass.
6. Verify configured code coverage requirements are satisfied.
7. Request the independent QA Reviewer assessment.

Do not bypass required reviews, branch protection, CI checks, or coverage requirements.

If a check fails, investigate and fix the underlying issue.

## 7. Completion

The task is ready for human review when:

- Implementation meets acceptance criteria.
- Relevant tests pass.
- Required CI checks pass.
- Copilot findings have been reviewed.
- QA review is complete.
- PR targets `master`.
- No unrelated changes are included.

Never merge the PR.

The human is the sole final reviewer and merge decision-maker.

## 8. Final report

Provide a concise report containing:

- Branch name.
- PR URL.
- Changed files.
- Tests and build checks executed.
- CI and coverage status.
- QA verdict.
- Unresolved issues or blockers.

Never report an operation as successful unless it has been confirmed.