# ADR-001: Keep achievement and guide-step states independent

**Status:** Accepted

**M4.2.1 amendment — M42-05 (approved).** A milestone requires complete Steam evidence and a current, complete schema. Manual and guide actions never unlock a Steam milestone. Schema expiry cannot invalidate historical archive eligibility under T01. See the [Steam decision record](../real-steam-integration-proposal.md#8-approved-decisions-and-specification-gates).

**M4.1.2 amendment — T01/T04 (approved).** Journey state is independent of achievement completion. Manual annotations, guide steps and fixture data cannot prove a real Steam milestone. Completion never archives or reactivates a journey.

**M4.1.3 clarification — T01.** Only the archive condition changes. An active or paused journey may be archived if and only if the account has at least one historical Steam-verified 100% milestone for that game under T04. Current percentage does not determine eligibility. Without a milestone, pausing an active journey and removing either remain available. New achievements never reactivate archived journeys. See the [product decision register](../../PRODUCT_VISION.md#6-approved-technical-decisions).

Persist `steam_achievement_state`, `manual_achievement_state`, and `guide_step_progress` as three independent concepts. A missing Steam response is unknown/unavailable, never a locked result. Display `steam_achievement_state` when present; display `manual_achievement_state` separately and never overwrite it during sync. A user can edit or clear `manual_achievement_state` without changing `steam_achievement_state` or `guide_step_progress`. Completing a guide step never automatically completes an achievement.

## Terminology

Use the following terms consistently across architecture decisions, API contracts, database models, and Android implementation:

- `steam_achievement_state`: achievement state observed from Steam, including its availability and observation timestamp.
- `manual_achievement_state`: a user-entered annotation about an achievement. It is independent of Steam observations and never changes Steam completion.
- `guide_step_progress`: a user's completion state for an individual guide step, scoped to a specific guide version.

Do not use the generic term `manual_state` when referring to these distinct concepts. `manual_achievement_state` and `guide_step_progress` are separate data models, operations, and user experiences. Changing `manual_achievement_state` never modifies `steam_achievement_state` or `guide_step_progress`.

**Consequence:** Counts must state which source they use. Schema absence or failed retrieval cannot contribute a false denominator.
