# ADR-003: Backend-controlled Steam OpenID and app sessions

**Status:** Accepted

The backend is the OpenID relying party and validates the assertion, return URL, nonce/replay status, and SteamID64. OpenID proves identity only; it does not grant private Steam-data access.

| Callback | Benefits | Costs/risks |
|---|---|---|
| Android App Links | Verified HTTPS domain association; stronger app ownership and less callback interception risk. | Requires a controlled HTTPS domain and hosted `assetlinks.json`, plus domain verification and setup. |
| Custom URL scheme | No domain association file or additional hosting; works with the local/zero-budget MVP setup. | Another app may register the same scheme and intercept the callback. |

**Decision:** use the fixed `platinumtracker://auth/callback` custom scheme for the MVP. Android generates random `state` and a high-entropy verifier, sends `state`, the verifier's S256 challenge, and the exact allowlisted redirect URI to the backend. After validating Steam OpenID, the backend redirects with `code` and `state`. The app checks `state` and exchanges the random, single-use code (2-minute expiry, bound to the S256 challenge) plus verifier over HTTPS. The verifier is never sent through the browser or callback URL. This reduces the value of an intercepted code without requiring a domain or dependency.

The app session is a random opaque token, stored in Android Keystore-backed encrypted storage; store only its hash server-side. It expires absolutely after 30 days and is revoked at logout; there is no refresh flow in the MVP. Expired sessions require sign-in again. Never put bearer tokens in URLs. Steam API keys remain server-side.

**Consequence:** Logging out revokes only the current application session and does not delete the account or its stored data. The MVP has no separate account or Steam disconnect operation. Account deletion is a separate operation defined by ADR-005 and ADR-007: it immediately disables the account, revokes all sessions, cancels further processing, and starts the applicable data-deletion process. Account deletion must never be triggered by logout or session expiration. To use the application again after logout or account deletion, the user must authenticate through Steam.

**Validation gate:** Phase 1 uses mocked OpenID responses and local callback validation only. Live OpenID checks, external-account connection, and any API-key creation require explicit human approval; successful validation and separate approval are prerequisites to real provider integration.
