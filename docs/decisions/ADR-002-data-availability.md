# ADR-002: Model unavailable Steam data explicitly

**Status:** Accepted

**M4.2.1 amendment — M42-05 (approved).** Keep Steam, manual and guide progress independent. Use complete Steam evidence for the base plus DLC denominator. Incomplete evidence means unknown current completion. Identify each set by a deterministic hash of sorted achievement identifiers. Deduplicate milestones by account, game and set. Shared schemas are initially valid for 24 hours. Refresh only during authorized sync. Expired or incomplete schemas cannot establish new milestones. A shared definition is never proof of a player's unlock. Schema validity does not set a lifetime for personal progress. See the [Steam decision record](../real-steam-integration-proposal.md#8-approved-decisions-and-specification-gates).

**M4.1.2 amendment — T04 (approved).** Record one milestone per account, game and distinct achievement set, only on complete verified Steam evidence of 100%. Compare achievement identifiers, not counts. Repeated syncs cannot duplicate a milestone. Record when the app verified it. Never fabricate a historical completion date. Keep history separate from the current base-game plus DLC percentage, including known unowned DLC. Incomplete evidence leaves the current percentage unknown. Preserve milestones through pause, archive and removal. Delete them with the account. A Trophy Room is not required for the MVP. The persistence schema, hash algorithm and canonical encoding remain open.

**M4.1.3 clarification — T01/T04.** A verified historical milestone remains sufficient evidence for archiving an active or paused journey even if the current percentage falls or becomes unknown. It does not establish current completion. Without such evidence the journey cannot be archived. New achievements do not reactivate it. See the [product decision register](../../PRODUCT_VISION.md#6-approved-technical-decisions).

Represent library visibility, schema availability, player-state availability, and request outcome separately. Distinguish private/restricted, unsupported/no schema, empty result, stale cached result, and transient failure. Calculate completion only from a successfully retrieved schema; unknown achievements remain unknown.

**Consequence:** UI and API return explicit states and timestamps rather than translating all missing data to empty lists or locked achievements.
