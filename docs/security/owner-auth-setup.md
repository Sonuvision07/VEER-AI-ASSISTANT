# Configure the VEER single-owner login

This guide describes the current single-owner authentication and access-control foundation. It is still a draft rollout: browser login UI, live database validation, full route-level tests, and the final owner-scoped uniqueness migration are not complete.

## 1. Generate the password verifier locally

Use Node.js 22+ on a trusted computer. Do not paste your password into ChatGPT, a browser console, GitHub, or a shell command that will be saved in shell history.

From the repository root:

```sh
npm install
npm run build --workspace @veer/server
```

Set the password in a temporary environment variable using your operating system's secure environment-variable mechanism, then run:

```sh
node --input-type=module -e 'import { createPasswordVerifier } from "./web/server/dist/auth.js"; console.log(await createPasswordVerifier(process.env.VEER_OWNER_PASSWORD))'
```

Copy the generated `scrypt$...` verifier directly into the server deployment's secret setting named `VEER_OWNER_PASSWORD_HASH`. Remove the temporary `VEER_OWNER_PASSWORD` environment variable immediately after use. Never commit either value.

The owner password must be 12–1024 characters. Use a unique password from a password manager.

## 2. Configure server secrets

Set these only in the server hosting provider's secret/environment settings:

- `VEER_OWNER_PASSWORD_HASH`: the generated scrypt verifier.
- `DATABASE_URL` (or `POSTGRES_URL`): Neon/Postgres connection string.
- `CLIENT_ORIGIN`: the exact trusted frontend origin, including scheme and port if applicable. Production must use HTTPS.
- `VEER_CLOUD_OWNER_ID` (optional): stable internal owner key; defaults to `primary`.

Do not put these values in frontend environment variables, source files, GitHub commits, or localStorage.

## 3. Current API behavior

- `POST /api/auth/login` accepts a JSON `password` and, on success, sets an HttpOnly, SameSite=Strict session cookie.
- `GET /api/auth/session` reports whether the cookie maps to a non-expired, non-revoked database session.
- `POST /api/auth/logout` revokes the current session and clears the cookie.
- Authenticated Knowledge API calls use the owner ID resolved from the server-side session; request parameters cannot choose the owner.
- Authenticated chat retrieval reads only that owner's Knowledge rows. Public chat does not read the shared Knowledge table.
- Provider-vault reads are restricted to a validated owner session; public chat can use only server environment-configured providers.
- Legacy NULL-owner Knowledge records remain on the separate administrator bearer-token path.

Sessions expire after seven days. The server stores a SHA-256 hash of the random session token, not the raw token.

Owner Knowledge writes (manual saves, review status changes, and chat auto-learning) are deliberately disabled unless `VEER_OWNER_KNOWLEDGE_WRITES_ENABLED=true`. Do not set this flag yet: migration 002 and its coordinated application rollout are not complete. Migration 001 alone is insufficient.

## 4. Important limitations before deployment

- A live database integration test and two-owner isolation test have not yet been run.
- Session table creation currently happens in the session-store path; move it to a reviewed migration/init strategy.
- The login throttle is in-memory and is not shared across multiple server instances.
- The final owner-scoped uniqueness migration is pending. The existing global `content_hash` unique constraint must be replaced in a coordinated code/schema rollout so one owner's content cannot collide with another owner's record.
- Browser login UI/session bootstrap and route-level authorization integration tests are not implemented.
- Existing legacy rows must remain NULL-owner/admin-only until an operator explicitly approves any adoption process.

Do not enable owner Knowledge writes, expose the login UI, or claim production-ready private account isolation until the migration, CI, and live database isolation tests are complete.
