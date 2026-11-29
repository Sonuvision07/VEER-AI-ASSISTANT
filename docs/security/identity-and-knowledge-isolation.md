# VEER identity and knowledge isolation decision

Status: Accepted architecture proposal for the first authenticated release
Scope: Web companion and server API
Decision date: 2026-11-29

## Context

The web client is a personal AI companion. It currently stores chats and memories in browser localStorage. The server is a small Node HTTP server backed by Neon/Postgres. Knowledge rows are globally shared and the existing VEER cloud bearer token is a single-owner service credential, not an end-user identity. The public chat route must continue to fail closed for shared knowledge until an authenticated owner context exists.

The first secure release should protect one private VEER instance for its owner. It should not pretend to support public multi-user accounts until signup, recovery, and tenant isolation are fully implemented.

## Decision: single-owner account first

Implement one owner account per VEER deployment. Do not add public registration in this phase.

- Configure an owner password verifier on the server (never a plaintext password in source control or browser code).
- Use Node's built-in scrypt with a random salt and constant-time comparison; avoid introducing an unreviewed password dependency for this small server.
- Create opaque, cryptographically random session tokens. Store only a SHA-256 hash of each token in Postgres.
- Deliver the token only in an HttpOnly, Secure-in-production, SameSite=Strict cookie with a bounded lifetime. Never put it in localStorage, query strings, or JavaScript-readable storage.
- Rotate or revoke sessions on login/logout; enforce expiry server-side.
- Validate Origin on state-changing browser requests and keep CORS restricted to the configured client origin. Cookie-authenticated state changes must have CSRF protection.
- Add login, session-status, and logout endpoints. Keep health and public web search unauthenticated only if their response does not expose private account or knowledge data.
- Require the authenticated owner session for chat access to saved knowledge, knowledge search/management/review/learning, and provider credential vault operations.
- Keep the existing VEER cloud bearer token as a separate break-glass/admin credential during migration. It must not be accepted as a browser login session or interpreted as a user ID.

## Knowledge ownership and migration

Add an explicit `owner_id` to knowledge rows and include it in every read/write path, including search, retrieval in chat, deduplication, auto-learning, conflict/staleness reports, review, update, and delete.

For the single-owner deployment, newly created knowledge rows use the server-derived owner ID (a constant internal owner key for this deployment), never a client-supplied owner ID. The API must ignore or reject owner IDs supplied in request bodies or query parameters.

Do not silently claim existing global rows for a user in an unknown/shared database. Add the ownership column as nullable first. Legacy rows with NULL owner remain admin-only until the instance operator explicitly adopts them after confirming that the database belongs to one private VEER instance. Document and test that adoption procedure before enabling owner reads of legacy rows.

Deduplication must be scoped to owner. A global unique content hash can otherwise cause one owner's save to overwrite or reveal another owner's record. Replace it with an owner-scoped unique constraint/index after migration.

## Required endpoints and authorization matrix

| Route group | Anonymous | Owner session | Admin bearer |
| --- | --- | --- | --- |
| `GET /api/health` | limited health only | same | same |
| `GET /api/search` | public search only, rate limited | allowed | allowed |
| `POST /api/chat` | no private knowledge context; preferably 401 once login UI is live | owner-scoped knowledge and chat | admin access only if explicitly required |
| `/api/knowledge/*` | deny | owner-scoped operations | legacy admin-only compatibility during migration |
| `/api/providers/keys` | deny | owner-scoped vault | admin-only compatibility during migration |
| `/api/auth/login` | allowed with rate limit | allowed | not applicable |
| `/api/auth/session` | anonymous response | current owner session | not applicable |
| `/api/auth/logout` | idempotent | revoke current session | not applicable |

Before enabling the browser UI, audit every route in `index.ts` and provider vault code; the matrix is a target, not a claim about current behavior.

## Implementation sequence

1. Add auth configuration validation, session table, scrypt verifier, token hashing, cookie parsing/setting, Origin checks, and unit tests. (Foundation added.)
2. Add login/session/logout endpoints with database-backed hashed sessions, seven-day expiry, HttpOnly cookie delivery, Origin checks, and a basic per-IP login throttle. (API foundation added; database integration still needs a live DATABASE_URL test.)
3. Add a minimal login screen and session bootstrap; keep secrets out of localStorage and frontend bundles.
4. Add owner identity to knowledge storage and all SQL operations; add a nullable migration and owner-scoped deduplication.
5. Protect provider credential vault endpoints and chat knowledge retrieval with the same server-derived owner identity.
6. Add integration tests proving anonymous denial, owner access, session expiry/logout, client-supplied owner ID rejection, and isolation between two synthetic owner IDs at the data layer.
7. Only then consider enabling private knowledge retrieval/auto-learning in normal chat.

## Security acceptance criteria

- No user-controlled owner ID can select another tenant.
- No session secret or provider key is returned to the browser as readable persistent storage.
- Session token hashes, not raw tokens, are stored in the database.
- Login has per-IP and per-account throttling; invalid credentials return generic errors.
- Cookies are Secure in production, HttpOnly, SameSite=Strict, and bounded by server-enforced expiry.
- State-changing cookie-authenticated routes validate Origin and CSRF protections.
- Every knowledge SQL query is owner-scoped, including aggregation and deduplication.
- Legacy unowned rows remain inaccessible to ordinary owner sessions until explicitly adopted.
- CI covers authentication, migrations, route authorization, and data isolation.

## Explicit non-goals

- No public self-service registration, email verification, password reset, OAuth, or multi-tenant SaaS in this phase.
- No client-supplied API key or cloud admin token.
- No automatic promotion of web snippets or imported legacy knowledge to verified status.


## Step 10/11 implementation note (2026-11-29)

A server-only `resolveOwnerContext` helper now parses the HttpOnly `veer_session` cookie, looks up the opaque token through the database-backed session store, and returns only the stored owner ID and expiry after validating both. It accepts no owner ID from request data. The session-status endpoint now uses this shared resolver. Unit tests cover valid resolution, malformed/missing cookies, expired sessions, invalid owner records, and session-store failures.

This is an identity-resolution foundation only. Knowledge routes still use the legacy admin bearer token, and chat still keeps private Knowledge disabled for ordinary public requests. No Knowledge SQL function has yet been switched to owner-scoped access; no login UI should be enabled. The helper's DB lookup has not yet been tested against a live Neon/Postgres database.
