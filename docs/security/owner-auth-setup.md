# Configure the VEER single-owner login

This guide configures the current authentication API foundation. It does not make Knowledge, chat, or provider-vault routes owner-session protected yet; do not treat it as a complete production login release.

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

Sessions expire after seven days. The server stores a SHA-256 hash of the random session token, not the raw token.

## 4. Important limitations before deployment

- A live database integration test has not yet been run.
- Session table creation currently happens in the session-store path; a reviewed migration/init strategy remains outstanding.
- The login throttle is in-memory and is not shared across multiple server instances.
- The returned owner identity is not yet applied as authorization middleware to chat, Knowledge, or provider-vault routes.
- Knowledge rows still need owner-scoped migration, SQL queries, deduplication, and isolation tests.
- Keep ordinary chat's shared Knowledge retrieval disabled until that work is complete.

Do not expose the login UI or claim private account isolation until the remaining authorization and integration tests are complete.
