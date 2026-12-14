# Phase 0 pilot validation checklist

**Status:** Not run. This checklist defines checks only; it does not assert API availability or grant guide reuse rights. No Steam API calls, account access, source-page downloads, or automated collection are authorized by this document.

## Local OpenID callback validation

No external host or tunnel is required for the local protocol-handling check. Run the Android app and backend locally (emulator host mapping or local-network address as appropriate) and use mocked OpenID responses/fixtures; do not contact Steam in this check. Live checks below are a pre-real-integration gate, not required to start mocked Phase 1. Obtain explicit human approval before API-key creation, external-account connection, or any live request.

- [ ] Confirm the browser can reach the local backend callback and that a valid mocked callback launches `platinumtracker://auth/callback` in the app.
- [ ] Confirm mismatched state, wrong verifier, expired/replayed handoff code, invalid return URL, and invalid OpenID fixture are rejected.
- [ ] Confirm session exchange succeeds only once, stores no token in URLs/logs, and logout revokes the token.
- [ ] Confirm account deletion revokes sessions and stops/cancels sync; verify successful deletion or the pending-cleanup deadline response.
- [ ] Confirm no callback path depends on a public domain, hosted `assetlinks.json`, tunnel, or third-party callback service.

This validates app/backend callback mechanics only. A live Steam OpenID end-to-end check remains a separate, explicitly approved validation activity.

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
