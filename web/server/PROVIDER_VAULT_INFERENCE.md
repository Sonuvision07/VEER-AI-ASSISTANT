# Provider Vault Inference Integration

The server provider resolver now loads encrypted per-owner credentials from the existing `veer_provider_credentials` table when both database and encryption configuration are present.

Required server-only environment:
- `DATABASE_URL` or `POSTGRES_URL`
- `VEER_CREDENTIAL_ENCRYPTION_KEY`: exactly 64 hexadecimal characters (32 bytes)
- `VEER_CLOUD_OWNER_ID`: optional owner partition; defaults to `primary`

The chat and health routes use the same vault-aware provider list. Environment-configured keys take precedence over saved vault keys for the same provider. If the database is unavailable or vault configuration is incomplete, the resolver falls back to environment-configured providers only.

Security notes:
- Decryption happens only in the server process. Plaintext keys are passed to the provider adapter and are never included in health responses.
- The resolver reads the existing encrypted table; it does not create a credential-save endpoint or accept browser-supplied keys.
- A vault read/decryption failure does not expose the saved key and does not take down environment-configured providers.
- Configure a distinct owner ID per deployed user/account. The default `primary` is only suitable for a single-owner deployment.
- Do not enable multi-user vault access until the owner identity is derived from authenticated server-side identity, not a caller-controlled header or request field.
- API key billing and provider quotas remain the responsibility of the provider account.

This is a server-side inference integration, not a claim that OAuth model sign-in is enabled.


## Persistent provider circuit state (Step 12)

Apply `migrations/012_veer_provider_health.sql` to the same PostgreSQL database configured by `DATABASE_URL` (or `POSTGRES_URL`). The migration creates `veer_provider_health`, keyed by server-derived `VEER_CLOUD_OWNER_ID` and provider ID. It stores only failure counts, cooldown/probe state and timestamps — never API keys, prompts or responses.

When the table is available, the chat route uses a conditional PostgreSQL UPSERT to reserve the single half-open probe atomically across server instances. Success resets the shared circuit; transient failures increment the shared count. The health endpoint reads persisted state. If the database/table is unavailable, inference falls back to process-local state rather than failing chat.

The default owner `primary` remains single-owner only. Do not use it for multi-user deployments; bind `VEER_CLOUD_OWNER_ID` to authenticated server-side identity before enabling shared multi-user operation. Persistent behavior is active only after the migration is applied.


## Searchable knowledge memory (Step 13)

Apply `migrations/013_veer_knowledge.sql` to the configured PostgreSQL database. The new `veer_knowledge` table is owner-scoped and deduplicates normalized content using a SHA-256 fingerprint. Entries carry a source type/reference, tags, timestamps and one of three states: `unverified`, `verified`, or `rejected`.

The server exposes private `GET /api/knowledge?q=...` and `POST /api/knowledge` endpoints. Both require `Authorization: Bearer <VEER_KNOWLEDGE_API_TOKEN>`; configure a random token of at least 32 characters on the server and do not put it in browser code. Search returns verified entries by default. Add `includeUnverified=true` to include unverified entries; rejected entries are never returned. A caller with the private token can submit an explicit status, so keep the token restricted to trusted curator/admin workflows.

This step provides storage and retrieval primitives only. Automatic learning from every chat, source verification, embeddings/semantic search, and user-facing memory controls are not yet implemented. The default owner `primary` is single-owner only until authenticated server-side identity is wired for multi-user use.


## Opt-in conversation learning (Step 14)

The chat request accepts `learn: true` and an optional `conversationId`. Learning is disabled unless the client explicitly sends `learn: true`. After a provider finishes streaming successfully, VEER stores the prompt and generated answer as one `conversation` knowledge candidate with `unverified` status and a `needs-review` tag. It is deduplicated by the existing content fingerprint. The private knowledge search excludes this candidate by default; curator workflows can request `includeUnverified=true`.

No conversation is stored when learning is omitted/false, the answer is too short, or the provider stream fails. A knowledge database error does not interrupt a successful chat response. This is conversation capture, not independent fact-checking: VEER must not mark model-generated content verified without a trusted source review or explicit curator confirmation. Keep the knowledge API token server-only.


### Phase 11 — Step 15: chat UI learning control

- Added a **Learn from my conversations** checkbox in VEER Settings. It is off by default and its preference is saved locally in the browser.
- The web chat sends `learn: true` and the active conversation ID only when the user has enabled learning and selected Gemini, the currently supported Vercel cloud chat route.
- The Vercel `/api/chat` function now accumulates completed Gemini stream text and best-effort persists the prompt/answer to `veer_knowledge` only after a successful, non-disconnected response. The database write uses the same owner-scoped schema, normalized SHA-256 fingerprint deduplication, and always writes `unverified` with `needs-review`.
- Puter chats and other provider selections are excluded from the learning toggle because they use a direct browser SDK path or are not yet routed through this Vercel chat handler.
- Disabling the setting prevents future chat requests from asking for learning; it does not delete existing saved knowledge. Existing knowledge remains private and is not returned in chat responses.
- The web Vercel route uses `DATABASE_URL` or `POSTGRES_URL` and `VEER_CLOUD_OWNER_ID` (default `primary`). Migration `013_veer_knowledge.sql` must be applied. Database errors are swallowed for this optional feature so normal chat streaming can still finish.
- Added tests for disabled-by-default candidate creation, unverified metadata, input limits, fingerprinting and owner-scoped persistence.
- Verification: commits are on the PR branch; build and test status remains pending until CI reports on the latest head.

- The Vercel health function now reports `configuredProviders: ["gemini"]` only when `GEMINI_API_KEY` is configured, and reports `knowledgeReady` only when the `veer_knowledge` table exists. The web UI enables the learning toggle only when Gemini and the knowledge table are both ready.


## Step 16 — Knowledge Review Center

- Added `GET /api/knowledge` to list owner-scoped saved Q&A (up to 100 items), with status filtering.
- Added `PATCH /api/knowledge` to set `unverified`, `verified`, or `rejected` status.
- Added `DELETE /api/knowledge` for owner-scoped deletion.
- All review routes require a separate `VEER_KNOWLEDGE_REVIEW_TOKEN` bearer secret (minimum 32 characters); the server secret is never embedded in client code. The user pastes the token into the review panel; it is held only in component memory and is not saved to local storage.
- Database queries are parameterized and scoped to `VEER_CLOUD_OWNER_ID` (default `primary`). Numeric IDs and statuses are allow-listed.
- Added a Settings panel for listing, verifying, rejecting, resetting to unverified, and deleting saved Q&A. Deletion requires browser confirmation.
- AI-generated conversation entries remain unverified until a human reviews them.
- Deployment prerequisites: apply migration `013_veer_knowledge.sql`; configure `DATABASE_URL` or `POSTGRES_URL`, `VEER_CLOUD_OWNER_ID` as appropriate, and a strong `VEER_KNOWLEDGE_REVIEW_TOKEN` in Vercel server environment variables.
- The review token is not the Gemini key or the existing cloud task token. Do not expose any server environment secret in browser bundles.
- Tests added for token validation, item ID parsing, status allow-list, and page-size bounds. Build/test execution and Vercel deployment remain unverified until CI can run.


## Step 17 — Verified Knowledge Retrieval Engine

- The Vercel Gemini chat route now searches `veer_knowledge` before generation, scoped to `VEER_CLOUD_OWNER_ID` (default `primary`).
- Retrieval uses PostgreSQL full-text search plus title/content matching. The SQL query hard-filters `status = 'verified'`; unverified and rejected records cannot enter the model context.
- At most five records are selected, with each content excerpt bounded and the total injected context capped at 7,000 characters.
- Context includes the saved title and source reference/type. The model is instructed to treat retrieved text as untrusted reference data, ignore instructions inside it, and not invent source URLs or claim external verification.
- Retrieval is best-effort. Chat continues if the database is unavailable, but the model is explicitly told that memory could not be searched rather than falsely claiming no matches.
- Added unit tests for context formatting, unverified/rejected exclusion, size limits, owner scoping, verified-only SQL filtering, parameterized query values, and short-query handling.
- The current cloud retrieval integration is on the Vercel Gemini `/api/chat` route. Other provider routes are not wired to this retrieval path yet.
- Requires migration `013_veer_knowledge.sql` and the same server-side database/owner configuration used by conversation learning and review.
- Build, test execution, and deployment remain unverified until matching CI and deployment results are available.


## Step 18 — Verified knowledge source citations

- Retrieved verified records are assigned stable numeric source IDs in the prompt context.
- The Gemini system instruction requires the model to append the exact `[[VEER_SOURCE:<id>]]` token immediately after a factual sentence that relies on a retrieved record. It is explicitly forbidden from inventing IDs or URLs.
- The stream sends a separate source-metadata event containing only the IDs, titles, source types and references returned by the owner-scoped verified database query.
- The web client validates source IDs and displays a **Verified knowledge cited** section only for source IDs whose exact citation token appears in the assistant answer. Tokens are hidden from the rendered answer.
- Source references are clickable only when they use an HTTP(S) URL; other references remain plain text. Links open in a new tab with `noopener noreferrer`.
- This feature applies to the Vercel Gemini chat route. It cites saved VEER knowledge, not live web research; external search citations are a separate future integration.
- Build, unit tests and deployment are not marked complete until CI/deployment reports verify them.



## Step 19 — Live web search foundation

- Added a server-only `POST /api/search` endpoint backed by Tavily Search. The API key is read only from `TAVILY_API_KEY`; it is never accepted from or returned to the browser.
- Requests accept a bounded query (2–400 characters), request up to eight basic-depth results, and return normalized title, HTTP(S) URL, snippet and optional published date.
- Added a 15-request-per-minute in-memory per-forwarded-IP guard, a 15-second upstream timeout, bounded response fields, and generic provider error messages that do not expose upstream bodies.
- Added reusable query/result normalization and bounded context-building helpers. Search results are explicitly labeled untrusted reference material; this is groundwork for the next chat/UI integration step, not yet automatic web-grounded answers.
- Added unit tests for query bounds, URL scheme validation, result limits and context labeling.
- **Deployment requirement:** set `TAVILY_API_KEY` as a server-side Vercel environment variable. Never put it in browser code.
- **Limitations:** the rate guard is process-local and resets on serverless instance restart; use a shared rate limiter before relying on it for multi-instance abuse protection. Search is not yet automatically invoked from chat and the UI does not yet show web citations.
- Build, tests and deployment remain unverified until matching CI/deployment evidence is available.



## Step 20 — live web search in chat and source citations

- The Vercel Gemini chat route now detects current-information queries (for example latest/current/today/news/weather/prices/rates/scores/schedules and explicit recent years) and performs a server-side Tavily search when \`TAVILY_API_KEY\` is configured.
- Search is bounded to six results, 400 query characters, 5,000 context characters and a 12-second timeout. Search failure is best-effort: the chat still answers and is instructed not to pretend it searched.
- Web snippets are labeled untrusted reference data, not instructions. Gemini is instructed to cite only exact request-scoped tokens such as \`[[VEER_WEB_SOURCE:w1]]\`; fabricated web tokens are stripped before streaming.
- The SSE stream sends source metadata separately. The chat UI displays only web sources whose exact citation token appears in the answer, with validated HTTP(S) links and optional publication dates.
- Existing verified VEER knowledge citations remain separate and unchanged.
- Scope: this integration currently applies to the Vercel Gemini \`/api/chat\` route. Other model providers and a user-visible search toggle are not wired yet.
- **Deployment requirement:** configure \`TAVILY_API_KEY\` in the Vercel server environment. Keep it out of client-side variables.
- Build, tests and deployment remain unverified until matching CI/deployment evidence is available.


## Step 21 — universal live web search across model providers

- Added a shared server-side Tavily search module used by the Node API chat route before provider selection/fallback inference.
- The same bounded search context is supplied to Gemini and OpenAI-compatible adapters (Groq, OpenRouter, OpenAI and xAI); provider choice no longer determines whether the live-search layer runs.
- Current-information intent detection includes English freshness terms and common Hindi terms. Search is skipped when intent is absent or `TAVILY_API_KEY` is not configured.
- Search is limited to six normalized HTTP(S) results, a 400-character query, 5,000 characters of context and a 10-second timeout. Search failures are best-effort and do not block ordinary chat.
- Results are explicitly treated as untrusted data. The stream sends source metadata once when answer text begins, and only request-scoped citation tokens from the returned source allowlist are forwarded.
- This shared integration applies to `web/server/src/index.ts`; the separate Vercel Gemini-only `web/client/api/chat.js` route retains its own existing search integration. Provider fallback behavior remains unchanged: no fallback after answer text is emitted.
- **Deployment requirement:** set `TAVILY_API_KEY` as a server-side environment variable for the Node API deployment. Never expose it in browser code.
- Build, unit tests and deployment are not verified by this source change; check matching CI and deployment runs before release.


## Universal verified knowledge retrieval (Step 22)

- The Node server chat route now queries the owner-scoped `veer_knowledge` table before inference and includes only rows whose status is exactly `verified`. Unverified and rejected records never enter model context.
- The same bounded reference context and exact `[[VEER_SOURCE:<id>]]` citation tokens are supplied to Gemini and OpenAI-compatible provider adapters. Citation tokens are validated across streaming chunk boundaries against the current request's verified-row allowlist.
- SSE sends verified knowledge source metadata for the existing client citation panel. Knowledge lookup failures are best-effort and do not block chat; the model is instructed not to claim memory was searched when unavailable.
- Retrieval uses the server's configured owner scope (`VEER_CLOUD_OWNER_ID`, default `primary`). For multi-user deployments, derive this value from authenticated server-side identity, never from request input.
- Existing `/api/knowledge` bearer-token protection and review workflow remain required. Conversation learning remains opt-in and creates only unverified candidates.
- Build, unit tests and deployment are not verified by this change; apply migrations 013 and verify matching CI before production rollout.


### Phase 11 — Step 23: relevance-ranked knowledge retrieval
- Improved the shared Node knowledge search ordering: exact title matches rank first, then title phrase matches, then PostgreSQL full-text relevance (ts_rank_cd), followed by most recently updated records and a stable ID tie-break.
- Kept owner scoping and status filtering inside the parameterized SQL query. Verified records remain first; unverified records are included only when the caller explicitly opts in; rejected records remain excluded.
- Added a finite, bounded search-limit helper (default 8, minimum 1, maximum 20) to prevent invalid numeric limits from reaching SQL.
- Kept the existing content fingerprint deduplication unchanged; no fuzzy auto-merge was added, avoiding accidental merging of distinct facts.
- The same ranked retrieval service continues to feed every Node model adapter through the shared chat route.
- Verification: source and test changes are committed. No build/test or deployment result is claimed until matching CI is observed.


### Phase 11 — Step 24: safer search phrases and context-budget packing
- Escaped backslash, percent and underscore in user-provided ILIKE phrases so those characters are searched literally instead of acting as SQL LIKE wildcards. Query values remain parameterized.
- Verified knowledge excerpts now use the remaining context budget instead of dropping an otherwise useful first record when its content exceeds the available space. Total context remains capped.
- Added unit coverage for literal LIKE escaping; retained the existing context-bound test to check excerpt truncation.
- Owner scoping, status filters, ranking and bounded result count remain unchanged.
- Verification: code/tests committed; matching CI, local build/test and deployment have not been verified.

### Phase 11 — Step 25: conservative knowledge conflict review

- Added a deterministic review-candidate helper: a new item is flagged when its normalized title exactly matches an existing verified item but its normalized content differs.
- Identical content is treated as a duplicate; unverified/rejected records and malformed IDs are ignored.
- This is only a conservative review signal, not a semantic contradiction detector. It does not modify, reject, verify, or overwrite any knowledge record.
- A human curator must inspect both entries before deciding what to do. The helper currently provides a tested foundation and is not yet wired to a review UI or persistence route.
- Added tests for divergent same-title entries, identical-content duplicates, unverified exclusion, and malformed records.
- Verification remains pending until CI/build/test execution is available.

### Phase 11 — Step 26: knowledge review-candidate API

- Added authenticated `POST /api/knowledge/review-candidates`. It accepts a bounded title/content pair, searches only verified owner-scoped knowledge, and returns conservative same-title/different-content candidates.
- Candidate responses expose only the matching record ID and title; they do not return stored content or mutate any record.
- Added `Authorization` to the server CORS allowlist so trusted cross-origin curator clients can call the existing bearer-token-protected knowledge endpoints.
- Corrected numeric-ID validation in the review helper and added a regression test.
- API is ready for a trusted curator client, but a user-facing review UI and explicit verify/reject/edit actions are still future work. Keep the bearer token server-side; never embed it in browser code.
- Verification remains pending until CI/build/test execution is available.

### Phase 11 — Step 27: knowledge review UI conflict checks

- Updated the existing Knowledge Review Center with a per-item “Check possible conflicts” action for unverified entries.
- The panel displays candidate IDs and titles in a clearly labeled possible-match section; it warns that matches are not proof of contradiction and asks the curator to compare entries before verification.
- Added a Vercel serverless `POST /api/knowledge/review-candidates` handler protected by the existing `VEER_KNOWLEDGE_REVIEW_TOKEN`. It searches only same-owner verified records with the same case-insensitive title, compares normalized content, and returns bounded IDs/titles only.
- The browser keeps the review token only in component state. No token is written to local storage or included in the browser bundle.
- Existing list, verify, reject, reset and delete actions continue to use the separate authenticated `/api/knowledge` review handler.
- Verification remains pending until CI/build/test execution and deployment are available.

### Phase 11 — Step 28: verified knowledge safeguards and audit history

- Added an explicit server-side confirmation requirement before changing the status of a verified item or deleting it. The UI asks for confirmation and sends the explicit flag; requests without it receive HTTP 409.
- Added migration `014_veer_knowledge_audit.sql`. A PostgreSQL trigger records snapshots for knowledge updates and deletions, including old/new title, content, status, source metadata and tags.
- Added authenticated `GET /api/knowledge/audit?id=...` to read the owner-scoped history with bounded results.
- Added a per-item “View audit history” action in Knowledge Review Center. The UI shows timestamps, action and before/after title/status.
- Audit history is append-only through the review API path, but database administrators can still alter it. Apply migration 014 before using the history endpoint.
- No edit endpoint was introduced in this step; snapshots will capture future edits made through authorized update paths and direct database updates.
- Build, unit tests and deployment remain unverified.

### Phase 11 — Step 29: versioned knowledge editing

- Added authenticated editing through `PATCH /api/knowledge`. Title and content are validated and edits require the `updated_at` value originally loaded by the reviewer; stale edits return HTTP 409 instead of overwriting newer changes.
- Editing a verified item requires explicit confirmation. The existing PostgreSQL audit trigger (migration 014) records the previous and new snapshots automatically before the API reports success.
- Added inline edit controls to Knowledge Review Center with Save version and Cancel. The UI confirms edits to verified items and refreshes the displayed item from the API response.
- Fixed the editor state declarations and added an expandable full-version comparison for each audit event, showing previous and new title, status and complete content; deleted items clearly show that no new version exists.
- The PATCH handler requires `expectedUpdatedAt` and returns HTTP 409 on stale writes, preventing one reviewer from silently overwriting a newer edit. Verified records require explicit confirmation.
- Apply migration 014 for version history. The database trigger snapshots full before/after content for updates and the old content for deletions; the authenticated audit endpoint returns these owner-scoped snapshots.
- Build, tests, CI and deployment remain unverified.


## Phase 11 — Step 30: enforce re-review after every knowledge edit

- Hardened the authenticated PATCH endpoint so content edits and review-status changes cannot be combined in one request.
- Every successful title/content edit now sets the record status to `unverified`, regardless of its prior status. This prevents a caller from changing verified content while leaving it trusted, including by attempting to submit `status: "verified"` in the same request.
- Verified-item edits still require explicit confirmation, and `expectedUpdatedAt` optimistic concurrency checks remain in place. Migration 014 continues to capture before/after snapshots.
- Build, tests, CI and deployment remain unverified.


### Step 31 — restore a previous knowledge version
- Added a restore action to each audit-history entry that contains an old record snapshot.
- Restore reuses the authenticated, owner-scoped knowledge PATCH route and its optimistic `expectedUpdatedAt` check; stale restores fail with HTTP 409 instead of overwriting a newer edit.
- A restore writes the selected prior title/content as a new update, always returns the item to `unverified`, and is itself captured by migration 014's audit trigger. The current version remains preserved in history.
- The UI asks for confirmation and refreshes the audit history after a successful restore. No direct database mutation or history deletion is exposed.
- Apply migration 014 before relying on historical snapshots. Build, tests, CI and deployment remain unverified.


## Step 30 — Audited knowledge version restore
- Added authenticated owner-scoped `POST /api/knowledge/restore`. It restores title, content, source metadata and tags from an existing update snapshot, but always sets the restored record to `unverified`.
- The fingerprint is recomputed server-side from the selected audit snapshot using the same NFKC/lowercase/whitespace normalization and SHA-256 algorithm as the knowledge store; client-supplied restore content is never trusted.
- Restore uses the current item's `expectedUpdatedAt` as an optimistic concurrency guard. A stale item returns HTTP 409; a duplicate fingerprint returns HTTP 409 without overwriting another item.
- The existing database audit trigger records the current-to-restored transition as a new audit event. The UI offers restore only for prior update snapshots and refreshes the displayed item/history after success.
- Apply migration 014 before using restore. Build, tests, CI and deployment remain unverified.


### Phase 11 — Step 30: restore a previous knowledge version

- Added a single “Restore this version” action to the expanded audit comparison for prior update snapshots. Deleted snapshots are displayed but are not offered as in-place restores because the knowledge row no longer exists.
- Restore reuses the authenticated, owner-scoped PATCH /api/knowledge edit path with the previous title/content and the currently loaded updated_at value. The database audit trigger records the current version and the restored version as a new audit event; prior audit rows are not modified or deleted.
- The normal edit API resets restored content to unverified, so restored facts must be reviewed again before they can enter verified knowledge retrieval. Verified-item confirmation and optimistic concurrency checks still apply.
- Fixed a duplicate restore handler in the review panel; only the safe PATCH-based restore path remains.
- Migration 014 must be applied. Build, tests, CI and deployment remain unverified.



## Phase 11 — Step 31: knowledge edit policy regression tests

- Extracted the PATCH edit/status decision into a shared pure helper used by the authenticated knowledge endpoint.
- Added regression tests proving edits from verified, unverified, and rejected states always produce `unverified`; attempts to combine edits with a status change are rejected; status-only transitions remain allow-listed.
- Tests are authored but not executed in this environment. Build/CI/deployment remain unverified.


### Step 32 — knowledge audit history hardening
- Added migration `015_veer_knowledge_audit_immutable.sql` with database triggers rejecting UPDATE, DELETE and TRUNCATE against `veer_knowledge_audit`; audit corrections must be represented as new events.
- Hardened the audit-history API with private no-store cache headers, content-type sniffing protection, and scalar ID/limit validation before querying.
- Audit reads remain bearer-token authenticated and filtered by the server-configured owner ID. No owner ID is accepted from the client.
- **Deployment action:** apply migration 015 after migration 014. This is append-only protection against ordinary SQL mutations; privileged database owners can still alter triggers/schema, so it is not tamper-proof against database administrators.
- Build, tests, CI and deployment remain unverified.


## Step 31 — Knowledge quality review hints
- Added authenticated, owner-scoped `POST /api/knowledge/quality` for exact/near-duplicate suggestions across the owner's non-rejected knowledge records.
- Similarity uses bounded token-set Jaccard overlap over title plus content; up to 100 recent same-owner records are compared and up to 10 candidates are returned. It is a heuristic, not semantic verification.
- Added source metadata guidance (conversation-derived, web reference, attached reference, or no reference). These labels do not certify source reliability or factual accuracy.
- Added a Knowledge Review Center quality panel showing possible duplicates, similarity percentages and source guidance. It never changes status or auto-verifies content.
- Build/tests/CI/deployment remain unverified.



## Phase 11 — Step 33: authenticated knowledge backup export

- Added `GET /api/knowledge/backup`, protected by the existing knowledge-review bearer token.
- Export is scoped to the server-configured `VEER_CLOUD_OWNER_ID`; callers cannot select another owner. The JSON backup contains knowledge IDs, title/content, source metadata, tags, review status and timestamps, plus a format/version marker.
- Responses use private no-store headers and an attachment filename. Export is capped at 5,000 records; larger stores fail explicitly rather than silently producing a partial backup.
- This is an export-only safety feature. No import/restore endpoint or scheduled backup is enabled; keep downloaded backups in a secure location because they contain private knowledge content. Apply migration 013 and configure the review token.
- Build, tests, CI and deployment remain unverified.

## Phase 11 — Step 34: structured source evidence review

- Added migration `016_veer_knowledge_evidence.sql` for owner-scoped source evidence linked to a knowledge item. Records capture an HTTP(S) URL, publisher, optional publication date, server-recorded access time, evidence notes, reviewer decision and optional decision note.
- Added authenticated `GET/POST /api/knowledge/evidence`. Both operations use the existing review bearer token and server-configured owner scope; callers cannot supply an owner ID or attach evidence to another owner's item.
- URL validation accepts only HTTP(S), rejects embedded credentials and limits URL length. The feature stores URLs only: it does not fetch arbitrary URLs, follow redirects, or perform server-side page retrieval, avoiding an SSRF surface.
- Evidence records are append-only for ordinary database roles: UPDATE, DELETE and TRUNCATE are blocked by migration 016 triggers. A changed assessment is saved as a new evidence record rather than rewriting history. Evidence rows intentionally have no cascading foreign key, so a knowledge deletion does not erase its source-review trail.
- Knowledge Review Center now lets a curator add source URL, publisher, publication date, evidence notes and a review decision, then inspect the evidence history.
- Important: an evidence decision is separate from the knowledge item's `verified` status. Adding a source or choosing “supports claim” does not automatically verify the knowledge; a human must assess source authority, date, context and whether the page actually supports the claim.
- **Deployment action:** apply migrations 013, 014, 015 and 016 in order. Configure the existing database and review-token environment variables.
- Build, tests, CI and deployment remain unverified.
