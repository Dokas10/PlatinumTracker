# ADR-001: Keep achievement and guide-step states independent

**Status:** Accepted

Persist `steam_achievement_state`, `manual_achievement_state`, and `guide_step_progress` as three independent concepts. A missing Steam response is unknown/unavailable, never a locked result. Display `steam_achievement_state` when present; display `manual_achievement_state` separately and never overwrite it during sync. A user can edit or clear `manual_achievement_state` without changing `steam_achievement_state` or `guide_step_progress`. Completing a guide step never automatically completes an achievement.

## Terminology

Use the following terms consistently across architecture decisions, API contracts, database models, and Android implementation:

- `steam_achievement_state`: achievement state observed from Steam, including its availability and observation timestamp.
- `manual_achievement_state`: a user-entered annotation about an achievement. It is independent of Steam observations and never changes Steam completion.
- `guide_step_progress`: a user's completion state for an individual guide step, scoped to a specific guide version.

Do not use the generic term `manual_state` when referring to these distinct concepts. `manual_achievement_state` and `guide_step_progress` are separate data models, operations, and user experiences. Changing `manual_achievement_state` never modifies `steam_achievement_state` or `guide_step_progress`.

**Consequence:** Counts must state which source they use. Schema absence or failed retrieval cannot contribute a false denominator.
