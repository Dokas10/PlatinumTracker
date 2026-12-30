# Phase 2B — Synthetic Tracking

Baseline [Phase 2A](../ROADMAP.md#d78--phase-2a-synthetic-library-foundation), master 523720b.
Read with [T01–T09](../PRODUCT_VISION.md#6-approved-technical-decisions),
[ADR-005](decisions/ADR-005-api-contract.md#tracking-list) and
[M42](real-steam-integration-proposal.md#8-approved-decisions-and-specification-gates).

## D87 — Approved by the Product Owner

Advance only synthetic Tracking using authenticated mock accounts and their own synthetic
Library snapshots. Support adding owned supported games, at most five active journeys per
account across devices, pausing, explicit reactivation, non-destructive removal, ordering
and a Tracked filter. Keep Archived visible and empty. Archiving requires historical
Steam-verified 100% evidence for that account and game, regardless of current completion.
Never infer or generate evidence, progress, timestamps of completion or Steam ownership.
Keep the four pilot games unchanged. Additional supported fixtures are test-only.

Require connectivity for every Tracking change. No offline writes or queued mutations.
No Steam traffic, synchronization, simulated refresh or background work. This limited
exception extends D78 only for synthetic Tracking. M42-08 still gates full integration.
Preserve D79–D86, environment and UUID isolation, account deletion and pending operations.
The Product Owner approved D88–D91 below. The implemented scope is synthetic only. Live integration remains gated.

## D88–D91 — Approved decisions

The normative [wire contract and error matrix](decisions/ADR-005-api-contract.md#tracking-list)
and [persistence rules](decisions/ADR-006-persistence-provenance.md#d87d91--synthetic-tracking-persistence)
replace the earlier proposals.

- **D88.** One strong account-wide ETag. Require If-Match for every mutation.
  Use 428 tracking_version_required when absent, 412 tracking_version_conflict
  on mismatch and 409 for domain conflicts. Refetch and reconcile uncertain or
  stale results without automatic replay. Repeating a satisfied request with a
  current version has no additional effect.
- **D89.** At capacity the player explicitly selects pause_app_id. Commit both
  transitions atomically or neither. Never silently replace the player's choice.
- **D90.** Require valid synthetic ownership and support only for addition and
  reactivation. Allow online pause, removal and reorder even without a usable
  Library. Loss of ownership or support preserves records and states. Active
  entries still occupy slots. No automatic transition or removal.
- **D91.** Preserve global order across tabs. Permute only the selected tab's
  positions. Tracked includes every membership present in the Library across
  all states, with Library search and alphabetical ordering.

## Boundaries and verification

D90 clarifies T01 eligibility at entry and reactivation. Management rights over
an existing record never confer game entitlement. T02 is deferred for this slice
under [ADR-004](decisions/ADR-004-sync.md#d87d91--phase-2b-boundary).
T03 disclosure, T04 evidence, T05/T06 cache and session limits, T07 Home priorities,
T08 spoiler rules and T09 adaptive design remain unchanged. Preserve M42-06 manual
choice and M42-07 isolation. M42-08 still gates real integration.

Use the [Phase 2B milestones](../ROADMAP.md#phase-2b--synthetic-tracking-d87d91)
for validation evidence. Tests cover sixth-game contention, a failed
second write during an exchange, replay after a lost response, cross-account
validators, retained active games absent from the Library, unavailable versus
empty snapshots, duplicate order IDs and denied archival without evidence.

## Phase 2B acceptance

The Product Owner approved all 30 manual criteria across 2B.4 (18/18) and
2B.5 (12/12). Independent QA accepted the corrections for stale writes, confirmed
removal and in-detail reactivation. All 464 local tests passed (351 backend,
100 Android JVM and 13 instrumented). Debug and Release assembled successfully.
The [consolidated results](../ROADMAP.md#phase-2b--synthetic-tracking-d87d91)
include official coverage, two-client HTTPS contention and offline restart evidence.

The synthetic slice is accepted for integration. D86 still cannot guarantee logout
if the process dies before any durable invalidation succeeds. The software-rendered
emulator comparison is indicative only. Physical-device performance is unverified.
This acceptance does not authorize live integration, synchronization or a merge.
