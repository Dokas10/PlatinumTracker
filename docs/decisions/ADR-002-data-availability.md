# ADR-002: Model unavailable Steam data explicitly

**Status:** Accepted

Represent library visibility, schema availability, player-state availability, and request outcome separately. Distinguish private/restricted, unsupported/no schema, empty result, stale cached result, and transient failure. Calculate completion only from a successfully retrieved schema; unknown achievements remain unknown.

**Consequence:** UI and API return explicit states and timestamps rather than translating all missing data to empty lists or locked achievements.
