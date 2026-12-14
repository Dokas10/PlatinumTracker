# ADR-001: Keep Steam and manual achievement state separate

**Status:** Accepted

Steam observations and user-entered status are stored independently. A missing Steam response is unknown/unavailable, never a locked result. Display Steam-confirmed state when present; show a manual state separately and retain it across sync. A user can edit or clear their manual state without changing the Steam record.

**Consequence:** Counts must state which source they use. Schema absence or failed retrieval cannot contribute a false denominator.
