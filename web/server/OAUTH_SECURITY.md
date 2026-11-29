# OAuth security foundation

The server now includes reusable PKCE S256 and signed OAuth state primitives.

- PKCE verifier is generated with cryptographic randomness; only its SHA-256 challenge belongs in the provider authorization request.
- OAuth state is HMAC-SHA256 signed, expires after 10 minutes, and is bound to the initiating session identifier.
- State secret must be a server-only environment secret of at least 32 characters.
- Callback handlers must still authenticate the same user session, validate exact provider/redirect URI, consume state once, exchange the code server-side, and store tokens in an encrypted vault.
- Do not expose verifier, state secret, access tokens, or refresh tokens to browser code or logs.

This is a security primitive, not a live OAuth integration. No callback route or token storage is enabled in this change.
