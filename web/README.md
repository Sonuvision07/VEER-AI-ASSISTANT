# VEER Web companion
This web client is part of the existing VEER repository. The Android application remains in /app and is not replaced.

## Phase 1
Responsive chat UI, local saved conversations, new/rename/delete, Markdown/GFM with code-copy buttons, image attachments, PDF text extraction (up to 25 pages), TXT/MD/CSV/JSON/LOG attachments, and server-side Gemini streaming proxy with basic per-IP rate limiting. Conversation history stays in this browser's local storage.

## Local setup
Requires Node.js 22+. From this directory run npm install. Copy server/.env.example to server/.env and add GEMINI_API_KEY there only. Start the API with npm run dev --workspace @veer/server and the UI with npm run dev --workspace @veer/client. Open http://localhost:5173.

The browser never receives the Gemini API key. Do not commit .env. Production must use HTTPS and a trusted CLIENT_ORIGIN. Text/PDF extraction, voice, 3D face, commands, cross-device sync and memory are subsequent phases.

## Encrypted provider credential vault (foundation)

A protected server endpoint is available at `/api/providers/keys` for provider credential metadata and storing/removing API keys. It requires the existing VEER cloud bearer token and a configured Neon/Postgres database. Keys are encrypted server-side using AES-256-GCM; configure `VEER_CREDENTIAL_ENCRYPTION_KEY` as 64 hexadecimal characters (32 bytes) in the server environment. Generate one with `openssl rand -hex 32`. Keep this encryption key separate from database backups and never commit it.

The endpoint currently provides a backend foundation only; provider connection testing via a saved-key test action is implemented, but the browser UI, user accounts, password recovery, and use of vault keys by chat are not yet implemented. The existing cloud token is a single-owner service credential, not multi-user login. Configure HTTPS and restrict CORS before production use.

## Web search and source-backed knowledge (Step 12)

The server exposes a lightweight web search endpoint:

- `GET /api/search?q=your%20question` — returns up to 8 DuckDuckGo search results with title, URL, and snippet. Search availability depends on the upstream search service and its HTML response; it is not a guaranteed Google Search API.

The persistent knowledge store uses the configured Neon/Postgres database:

- `GET /api/knowledge/search?q=topic` — searches saved source material.
- `POST /api/knowledge/learn` — saves a source record. Requires `Authorization: Bearer <VEER_CLOUD_API_TOKEN>` and JSON fields `title`, `content`, `sourceUrl`, and `sourceName`.

Knowledge items are deduplicated by SHA-256 content hash and are always stored with `verification_status=unverified`. Saving a search snippet does not make it a fact. Cross-check important claims against independent, reliable sources before marking or using them as verified. Step 13 connects chat to saved knowledge and conditional web search. Step 14 adds a composer Web toggle, source links attached to streamed answers, and a protected human review API. Chat checks saved knowledge when the database is configured, and searches the web for time-sensitive queries or when `webSearch: true`. Retrieved notes remain unverified until a human reviews them; web snippets are labeled as untrusted. Search is best-effort and may be skipped if upstream is unavailable.\n\nKnowledge review endpoints require `Authorization: Bearer <VEER_CLOUD_API_TOKEN>`:\n- `GET /api/knowledge/review` lists up to 20 unverified items.\n- `POST /api/knowledge/review` with JSON `{ "knowledgeId": "<item-id>", "verificationStatus": "verified" }` or `"rejected"` updates the status. Do not expose the bearer token in public client code.

For persistent storage, configure `DATABASE_URL` (or `POSTGRES_URL`) and `VEER_CLOUD_API_TOKEN` on the server. Never expose the cloud token in browser code or commit it to Git.


## Step 15–16: Knowledge Manager

In the Connections & Plugins panel, enter the server-side `VEER_CLOUD_API_TOKEN` in the password field. The token is held only in page memory and cleared when the panel closes or the page reloads. The Knowledge Manager can load pending items, approve them as human-reviewed, or reject them. Step 16 adds search across title/content/source name and status filters for pending, approved, rejected, or all records. The protected endpoint is `GET /api/knowledge/manage?status=all&q=topic`; allowed status values are `all`, `unverified`, `verified`, and `rejected`. Results are capped at 40. A human-reviewed status is not a guarantee that the stored claim is correct. The older `/api/knowledge/review` endpoints remain available.


## Step 17: Opt-in automatic knowledge learning

The chat composer has a separate **Learn** toggle. To collect search material, the user must turn on both **Web** and **Learn** for that request. The server owner must also set `VEER_AUTO_LEARN=true`; it is disabled by default. Persistent storage additionally requires `DATABASE_URL` (or `POSTGRES_URL`).

When all three conditions are met, VEER saves at most three eligible DuckDuckGo result snippets from that request. Items are deduplicated by SHA-256 and remain `unverified`; this feature never approves or verifies content. Short snippets and non-HTTP(S) URLs are skipped. Database save failures do not block the chat response. The Knowledge Manager remains the place to review, reject, or mark items as human-reviewed. Do not enable this on a public shared instance unless users understand that opted-in search snippets are stored in its database.


## Step 18: Knowledge quality review

The Knowledge Manager includes a protected `GET /api/knowledge/quality` report. It flags possible conflicts when two records have the same normalized title but different content, and lists records older than 180 days as stale-review candidates. The report is a review aid only: same-title differences do not prove factual contradiction, and old records are not automatically wrong. No records are edited, deleted, verified, or rejected by this report. Access requires the VEER cloud bearer token; database configuration is required.
