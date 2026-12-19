# Phase 0 pilot validation checklist

**Status:** Live provider and source checks have not run. M1 local transport and M2 backend checks are recorded separately below. This checklist defines checks only; it does not assert API availability or grant guide reuse rights. No Steam API calls, account access, source-page downloads, or automated collection are authorized by this document.

## Completed local and backend validation

- [x] M1 local TLS passed trusted loopback checks. Plaintext, hostname mismatch and untrusted issuers were rejected. The product owner separately confirmed Android emulator HTTPS.
- [x] M2 backend mock authentication, persistence and regression checks passed. See [Decisions 31–48 and hosted evidence](phase1a-technical-readiness-proposal.md). Copilot review of PR #5 remains unconfirmed.

## Pending Android and account lifecycle validation

The following checks cover complete client/server journeys. Keep them open until all components have been exercised. M2 uses a mock authorization endpoint and does not receive a Steam assertion. Test provider-specific assertion and state checks only in the separately authorized integration phase.

No external host or tunnel is required for the local protocol-handling check. Run the Android app and backend locally (emulator host mapping or local-network address as appropriate) and use mocked OpenID responses/fixtures; do not contact Steam in this check. Authentication session exchange must still use HTTPS, including locally, with a trusted development certificate and appropriate trust configuration in the Android development environment. No HTTP exception or insecure fallback is permitted. Production certificate and hosting configuration remain separate deployment concerns and are not authorized here. This local check does not authorize live Steam/OpenID requests or external-account connections. Live checks below are a pre-real-integration gate, not required to start mocked Phase 1. Obtain explicit human approval before API-key creation, external-account connection, or any live request.

- [ ] Confirm the browser can reach the local mock authorization endpoint and that a valid mocked callback launches `platinumtracker://auth/callback?attempt_id=<non-authorizing-reference>` (or a bare callback) in the app. Verify that no authentication credential appears in the callback URL and that exchange sends `attempt_id` plus the verifier over verified HTTPS.
- [ ] On first launch, confirm no Library, Tracking, or other application functionality is accessible before authentication; there is no guest mode or fallback. Verify this gate with the mock identity only and make no live Steam/OpenID request.
- [ ] Confirm rejection of a wrong verifier, an expired or replayed single-use handoff and an invalid redirect URI. Verify that backend exchange validates the attempt and verifier, consumes the handoff atomically, and returns the access token only in the HTTPS response body.
- [ ] Confirm each login attempt is valid for 10 minutes from creation and its expired record is retained for 24 hours after expiry before purge. Retention must not extend validity. Under Decision 29, confirm that retained-expired, unknown, and purged attempts all return the same HTTP `410 Gone` response: `{"error":{"code":"login_attempt_expired","message":"The authentication attempt has expired. Please start again."}}`. Verify no attempt-existence disclosure, no `401 invalid_session`, no new code, and that Android abandons the attempt and starts a new one without clearing an existing authenticated session.
- [ ] Confirm session exchange uses HTTPS with the per-developer CA and backend certificate containing IP SAN `10.0.2.2`; verify Uvicorn TLS, debug-only Android trust, hostname/IP verification, and cleartext-disabled behavior, with no HTTP fallback or validation bypass. Confirm the local CA is absent from release configuration, no token is stored in URLs/logs, and logout revokes only the current session while preserving the account and its data.
- [ ] Confirm unknown, expired, and revoked tokens return `401 invalid_session`; Android ends the local session without inferring deletion and suspends pending operations until validated reauthentication to the same original account (T06).

- [ ] Verify T06 suspension survives restart and account switching. Require validated reauthentication to the same account before replay. Confirm deletion clears local data and pending operations.
- [ ] Inject failure of the initial account-deletion transaction. Verify HTTP `503` with `{"error":{"code":"deletion_not_started","message":"Account deletion could not be started. Please try again."}}`, no partial account deactivation/session revocation, no pending operation outside that transaction, and no deletion processing. Verify the client may retry safely.
- [ ] Simulate an uncertain initial-transaction commit outcome. Verify reconciliation distinguishes: `active` plus no operation is normal and a new deletion attempt may be considered; `deleting` plus an operation reuses/resumes it; `deleting` plus no operation fails closed under Decisions 24–25 without reactivation, operation recreation, or cleanup, emits a sanitized operational error, and uses existing generic server-error behavior; account and operation both absent is completed; only indeterminate persisted state returns HTTP `503` with `{"error":{"code":"deletion_status_unknown","message":"Account deletion status could not be confirmed. Please try again later."}}`. Verify Android does not infer deletion, terminate the session, automatically retry, or initiate another deletion request. Do not claim deletion started/completed while state is unknown.
- [ ] Simulate an uncertain final deletion commit. Verify reconciliation distinguishes: account and operation both absent is completed; `deleting` plus an operation resumes recovery; `deleting` plus no operation fails closed under Decisions 24–25 without reactivation, operation recreation, cleanup, or success; `active` plus no operation is normal and is not the Decision 24 inconsistent state; only indeterminate persisted state returns HTTP `503` with `{"error":{"code":"deletion_finalization_unknown","message":"Account deletion completion could not be confirmed. Please try again later."}}`. Verify the inconsistent state uses existing generic server-error behavior; no deletion-specific response is introduced.
- [ ] Verify all five Decision 24 state combinations: `active`/no operation is normal; `deleting`/operation resumes recovery; `deleting`/no operation fails closed and requires explicit reconciliation; absent account/absent operation is completed; indeterminate state uses the uncertainty contract for the relevant transaction phase. Confirm the inconsistent state emits only a sanitized operational error and uses existing generic server-error behavior. Verify Android does not infer deletion, terminate the session, automatically retry, or initiate another deletion request.
- [ ] Verify that after the initial transaction commits, a mandatory-cleanup failure persists/retains the pending deletion operation and returns HTTP `503` with `error.code: "deletion_incomplete"`. Confirm the account remains disabled, account-scoped operations are rejected, and Android clears local authentication/outbox. Verify mandatory cleanup succeeds before `204`/`202`, and `202` is only for remaining Steam-derived cleanup.
- [ ] Verify the approved SQLite persistence model: preserve `0001_initial.sql`; create separate `login_attempts` and `auth_handoffs` tables in the authentication migration, followed by account-deletion tables in the account-deletion migration. Confirm state-hash/challenge-only storage, PKCE verifier exclusion, attempt/handoff expiry and retention, single-use consumption, cleanup indexes, and same-local-file worker concurrency. Also verify `users`, `app_sessions`, and `pending_account_deletions`; identity/status CHECK constraints; foreign keys and cascades; uniqueness and indexes; UTC epoch-millisecond timestamps; UUID text identifiers; `leased`/`retry_wait` constraints; and account-owned rows plus pending operation removed atomically. Confirm no persisted `deleted` state or retained authentication tombstones; `deletion_worker_health` is optional when an equivalent heartbeat exists.
- [ ] Verify Equal Jitter applies from the very first retry: initial backoff interval 30 seconds, randomly selected actual first delay 15–30 seconds; intervals double after each failure and cap at one hour; retries continue indefinitely until mandatory deletion completes. Verify startup scan, 30-second polling, five-minute leases renewed every minute, stale-worker fencing, crash reclaim, idempotency, and no account reactivation.
- [ ] Verify the approved monitoring conditions: Warning for pending age >15 minutes, at least 3 consecutive failures, due work unclaimed >60 seconds after eligibility, and lease unrecovered >60 seconds after expiry; Page for pending age >1 hour, at least 5 consecutive failures, no worker heartbeat/poll >2 minutes, due work unclaimed >5 minutes after eligibility, and at least 2 lease expirations for the same operation within 15 minutes. Confirm structured logs/metrics and heartbeat omit tokens, Steam IDs, token hashes, account identifiers, and sensitive raw exception data. External alert provider/integration remains unselected and unconfigured.
- [ ] Confirm no callback path depends on a public domain, hosted `assetlinks.json`, tunnel, or third-party callback service.

This validates app/backend callback mechanics only. A live Steam OpenID end-to-end check remains a separate, explicitly approved validation activity.

## Provider callback validation (separately gated)

- [ ] When provider validation is authorized, verify rejection of mismatched state, invalid return URLs and invalid OpenID assertion fixtures. Never infer provider validation from a successful mock exchange.

## Steam API checks

Run only after separate approval and valid server-side API configuration. Use a user who requested the check and whose game details are visible. Record date, endpoint, app ID, response outcome, and sanitized evidence; never record API keys or unnecessary personal data.

For each candidate:

- [ ] `IPlayerService/GetOwnedGames`: check whether the game appears when game details are visible. Distinguish private/restricted from an available empty result.
- [ ] `ISteamUserStats/GetSchemaForGame`: check whether an achievement schema is returned for the App ID; record unavailable/error separately.
- [ ] `ISteamUserStats/GetPlayerAchievements`: check whether player state is returned for the consenting test user. Confirm field meanings and schema-to-state mapping; do not infer missing data means locked without evidence.
- [ ] Record request latency, retry outcome, response completeness, and whether the agreed 5-second call timeout/overall sync budget would classify it as unavailable, failed, or timed out.

| Candidate | App ID | API validation | Guide/source rights review | Candidate evidence classes to assess (not vetted) |
|---|---:|---|---|---|
| Portal 2 | 620 | Pending | Pending | Official materials; Steam Community guides; game wiki. Review claims involving single-player/co-op separately. |
| Stardew Valley | 413150 | Pending | Pending | Official materials; game wiki; Steam Community guides. Review any time-sensitive or missable claim individually. |
| Hades | 1145360 | Pending | Pending | Official materials; game wiki; Steam Community guides. Review progression and ending claims individually. |
| Terraria | 105600 | Pending | Pending | Official materials; game wiki; Steam Community guides. Review progression and collectible claims individually. |

## Guide source rights and evidence checks

Perform manually, source by source and item by item. Do not scrape, bulk-download, bypass access controls, or assume that public visibility permits reuse.

- [ ] Record canonical URL, source type, author/publisher, access date, and applicable terms/license version.
- [ ] Check whether automated access is permitted before using an adapter; stop if terms, robots guidance, login walls, or anti-bot controls disallow the proposed access.
- [ ] Determine separately whether facts may be referenced, text may be quoted/adapted, images may be used, excerpts may be stored, and attribution/share-alike requirements apply. Record permission evidence where needed.
- [ ] Default to linking and independently written summaries. Publish copied/adapted material only with documented rights clearance.
- [ ] Link each gameplay claim to its supporting source. Record reviewer and verification date; keep conflicting/unknown claims explicit.
- [ ] Track rights status separately from factual/editorial status. Recheck sources before publication and after material source/terms changes; remove material if reuse rights are absent or withdrawn.

**Per-game completion record:** API checks for all three endpoint groups recorded; at least one source reviewed for access and reuse rules; claim evidence and rights decisions recorded for any proposed guide content; gaps and curation time documented. The pilot does not require full achievement-guide coverage.
