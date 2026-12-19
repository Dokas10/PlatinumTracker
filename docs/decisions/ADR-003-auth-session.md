# ADR-003: Backend-controlled Steam OpenID and app sessions

**Status:** Accepted, revised 2026-12-15 to document the approved mandatory-authentication gate, Decisions 26–29 authentication callback/attempt behavior, and local HTTPS architecture and mkcert development workflow.

**M3 mock authentication (Decisions 51–52).** A singleton generation is valid only for the single mock identity. Login creation captures it under the SQLite write lock. Authorization and exchange reject stale generations or deletion in progress using the existing expired-attempt contract. Initial disablement and final removal each advance the generation atomically. An exchange that commits first loses its session at disablement. A later exchange cannot use an earlier attempt or handoff. Only a fresh attempt after removal may create a new account UUID. Preserve attempt retention and callback rules. Never restore removed sessions.

The backend is the OpenID relying party and validates the assertion, return URL, nonce/replay status, and SteamID64. OpenID proves identity only; it does not grant private Steam-data access. This describes the intended real-provider architecture; Phase 1A uses mocked authentication only and does not perform OpenID assertion validation.

| Callback | Benefits | Costs/risks |
|---|---|---|
| Android App Links | Verified HTTPS domain association; stronger app ownership and less callback interception risk. | Requires a controlled HTTPS domain and hosted `assetlinks.json`, plus domain verification and setup. |
| Custom URL scheme | No domain association file or additional hosting; works with the local/zero-budget MVP setup. | Another app may register the same scheme and intercept the callback. |

**Decision:** use the fixed `platinumtracker://auth/callback` custom scheme for the MVP. Android generates random `state` and a high-entropy PKCE verifier, sends `state`, the verifier's S256 challenge, and the exact allowlisted redirect URI to the backend over HTTPS. The backend stores only the SHA-256 hash of `state` and the PKCE challenge, never the verifier. Each login attempt is valid for 10 minutes from creation; expired attempts cannot be authorized, completed, or exchanged, and the client must start a new attempt. Expired attempt records are retained for 24 hours after expiry and then purged; this retention does not extend validity. The server validates expiry throughout the flow, and client-side timers are not authoritative.

In a real provider integration, after validating the provider response, the backend completes the login attempt and creates a server-side, single-use authentication handoff. Phase 1A does not perform this provider interaction. Instead, `GET /api/v1/auth/mock/authorize?attempt_id=<attempt_id>` simulates successful authorization by the fixed mock provider, validates that the attempt exists, is unexpired, and has not already been completed, atomically creates the single-use handoff, and redirects with HTTP `302` to the allowlisted Android callback, `platinumtracker://auth/callback?attempt_id=<attempt_id>`. The redirect contains only the non-authorizing attempt reference. Replayed authorization or exchange cannot create another handoff or session.

The browser redirects to `platinumtracker://auth/callback?attempt_id=<non-authorizing-attempt-reference>`; a bare callback is also valid. The callback URL contains no authorization code, handoff credential, PKCE verifier, bearer token, or other authentication credential. Android submits `attempt_id` and the original PKCE verifier to `POST /api/v1/auth/steam/exchange` over verified HTTPS. The backend validates the attempt and verifier against its stored challenge and atomically consumes the handoff. It returns the opaque access token only in the HTTPS response body. No authentication credential may appear in any URL.

The handoff is distinct from the login attempt: it expires two minutes after creation and can be consumed only once. The authenticated session expires 30 days after issue. Expired or consumed handoffs are removed by periodic cleanup. Under Decision 29, retained-expired, unknown, and purged attempts all receive the same existing HTTP `410 Gone` response with `error.code: "login_attempt_expired"` and the existing message. The response does not disclose whether the attempt existed or was purged, is not `401 invalid_session`, and does not clear an existing Android session; Android abandons the attempt and starts a new one. No additional error code or response contract is introduced.

Authentication session exchange must use HTTPS in every environment, including local development. Local development requires a trusted development certificate, with certificate trust configured appropriately for the Android development environment. No HTTP exception or insecure fallback is permitted. Production certificate and hosting configuration are separate deployment concerns and are not authorized by this decision. This requirement does not authorize live Steam/OpenID requests or external-account connections.

**Approved Phase 1A local HTTPS architecture:** each developer uses an individual local CA, generated and installed with mkcert via Chocolatey on Windows. The backend certificate includes `10.0.2.2` in its IP SAN and is served with Uvicorn's native TLS support. Copy only the public CA certificate into a Git-ignored Android debug resource and trust it only through debug Network Security Configuration. If browser/custom-tab navigation requires it, install the public CA in the disposable emulator's user CA store. Keep hostname/IP certificate verification enabled and disable cleartext traffic completely. Private CA and backend keys remain on the developer's machine and are never shared or committed. Renew backend leaf certificates using the existing CA; if the CA changes, update the local debug trust configuration. Production certificates and hosting remain separate decisions.

The app session is a random opaque token, stored in Android Keystore-backed encrypted storage; store only its hash server-side. It expires absolutely after 30 days and is revoked at logout; there is no refresh flow in the MVP. Expired sessions require sign-in again. Never put bearer tokens in URLs. Steam API keys remain server-side.

Authentication is mandatory before first-launch access to any application functionality; the MVP has no guest mode or guest fallback. Phase 1 must exercise this gate with mocked authentication only. This product requirement does not authorize a live Steam/OpenID request or external account connection; real provider integration requires separate explicit approval.

**Consequence:** Logging out revokes only the current application session and does not delete the account or its stored data. The MVP has no separate account or Steam disconnect operation. Account deletion is a separate operation defined by ADR-005 and ADR-007: it immediately disables the account, revokes all sessions, rejects further account-scoped operations, and starts the applicable mandatory data-deletion process. Any residual Steam-derived cleanup after mandatory deletion is governed exclusively by the separate recovery mechanism defined in ADR-005. Account deletion must never be triggered by logout or session expiration.

**Validation gate:** Phase 1 uses mocked authentication only. Android validates and handles the allowlisted custom-scheme callback as a non-authorizing delivery of `attempt_id` (or a bare callback), then completes authentication through the backend session-exchange endpoint over verified HTTPS. No live OpenID validation, external-account connection, or API-key creation is authorized. Successful validation and separate human approval are prerequisites to real provider integration.

## Approved M2 trust boundaries (Decisions 32–33 and 39–41)

Build the mock authorization URL from `AUTH_BASE_URL` alone. Never derive its authority from request metadata, including Host or forwarded headers. Keep the existing non-authorizing attempt reference. Require both settings at startup before opening the database. The local launcher supplies the pair only when neither is set.

```env
AUTH_BASE_URL=https://10.0.2.2:8000
ALLOWED_HOSTS=10.0.2.2,localhost,127.0.0.1
```

Require an absolute HTTPS origin whose hostname is explicitly allowed. Remove the optional root slash, lowercase hostnames and render valid ports as decimal integers. Reject credentials, queries, fragments, other paths, invalid ports, whitespace, controls and ambiguous authorities. Require comma-separated ASCII hostnames or unambiguous IPv4 addresses. Reject blank entries, wildcards, ports in host entries, malformed labels and hosts longer than 253 characters. Never add implicit hosts.

Keep Uvicorn proxy headers disabled. Apply TrustedHostMiddleware first. A private FastAPI APIRoute on the authentication router verifies the request scheme before FastAPI reads the body, parses credentials or resolves dependencies. Preserve public routing, methods and existing exception handlers. See [ADR-005](ADR-005-api-contract.md) for the five protected routes and error precedence.

Compare the stored and calculated S256 challenges with `hmac.compare_digest` after checking expiry and replay. Preserve URL-safe unpadded Base64, the original transaction and atomic consumption with session creation.
