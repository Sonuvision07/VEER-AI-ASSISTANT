# OAuth security foundation

The server now includes reusable PKCE S256 and signed OAuth state primitives.

- PKCE verifier is generated with cryptographic randomness; only its SHA-256 challenge belongs in the provider authorization request.
- OAuth state is HMAC-SHA256 signed, expires after 10 minutes, and is bound to the initiating session identifier.
- State secret must be a server-only environment secret of at least 32 characters.
- Callback handlers must still authenticate the same user session, validate exact provider/redirect URI, consume state once, exchange the code server-side, and store tokens in an encrypted vault.
- Do not expose verifier, state secret, access tokens, or refresh tokens to browser code or logs.

The API route handlers and encrypted token vault are implemented, but they are not yet a live usable sign-in experience: no trusted login/session-issuance endpoint exists, provider credentials are not registered here, and no deployment or end-to-end provider test has been performed.


## Authenticated OAuth API routes (Phase 11, Step 11.11)

The web client API now exposes provider-specific routes:

- `POST /api/auth/github/start`
- `GET /api/auth/github/callback`
- `POST /api/auth/google/start`
- `GET /api/auth/google/callback`

The start routes require an existing unexpired HttpOnly session cookie and a valid CSRF cookie/header pair with an exact HTTPS `Origin` matching `VEER_PUBLIC_URL`. The server derives the owner from the session row; no owner ID, redirect URL, provider endpoint, or client secret is accepted from request input. The start response contains the provider authorization URL and short-lived expiry; the browser should navigate to that URL.

The callback routes require the same authenticated session cookie. They consume the owner/provider/redirect-bound transaction once, exchange the code server-side using the encrypted PKCE verifier, verify the provider identity, and store provider tokens in the encrypted token vault. The callback redirects only to the fixed `/settings/connections` path on `VEER_PUBLIC_URL`, with a generic success/failure marker.

Required server-only environment values:

- `VEER_PUBLIC_URL`: bare HTTPS origin, e.g. `https://your-deployed-domain.example`
- `VEER_OAUTH_STATE_SECRET`: random secret with at least 32 bytes
- `VEER_OAUTH_TRANSACTION_ENCRYPTION_KEY` (also used by the OAuth token vault): random secret with at least 32 bytes
- `GITHUB_CLIENT_ID` and `GITHUB_CLIENT_SECRET` for GitHub
- `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` for Google

Register exact callback URLs with each provider:
- `https://your-deployed-domain.example/api/auth/github/callback`
- `https://your-deployed-domain.example/api/auth/google/callback`

**Important rollout blocker:** these routes do not create a login session. A trusted sign-in/session-issuance flow must first verify a provider identity and call `createUserSession`; do not create sessions from a user-supplied owner ID or the shared `VEER_CLOUD_OWNER_ID`. Until that login issuer exists and is deployed, the OAuth start routes correctly return 401 for users without a valid session. Provider app credentials and environment secrets must also be configured in the deployment environment. No live provider connection has been verified.
