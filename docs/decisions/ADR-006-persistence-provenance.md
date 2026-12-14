# ADR-006: Keep persistence portable and guide evidence traceable

**Status:** Accepted

Use Room on Android and SQLite for the local backend. Use stable identifiers, UTC timestamps, explicit versioned migrations, and relational records; avoid database-specific behavior that blocks later PostgreSQL use. Do not provision a hosted database for the MVP. Persist Steam and manual progress separately. Guides are versioned; each claim links to evidence, and each source records author/publisher, URL, access date, attribution, rights basis/license or permission evidence, allowed uses, and review date. Factual verification and rights clearance are independent.

**Consequence:** `DELETE /api/v1/account` disables the account, revokes sessions, and cancels sync before deleting user-specific Steam-derived records. Delete in the request where possible; retry pending cleanup at startup/hourly and finish within 30 days. Retain minimal non-identifying operational logs for 30 days. Keep migrations explicit and local; no hosting is implied.
