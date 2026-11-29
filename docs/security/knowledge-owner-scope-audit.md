# Knowledge owner-scope audit

Status: Audit complete; implementation intentionally not enabled
Date: 2026-11-29
Branch: phase-11/owner-auth-architecture

## Current security boundary

- The session API authenticates a single deployment owner, but no route currently consumes the returned owner ID as an authorization context.
- Knowledge API routes still require the separate `VEER_CLOUD_API_TOKEN` administrator bearer credential.
- Normal chat only retrieves saved Knowledge when that admin bearer credential is supplied. Automatic learning is gated by the same credential plus both opt-in flags.
- This is fail-closed for anonymous public chat, but it is not owner-session-based Knowledge access.
- The Knowledge table is global: `content_hash` is globally unique and there is no `owner_id` column.

## SQL access inventory

| Function / route use | SQL behavior | Required owner treatment |
| --- | --- | --- |
| `saveKnowledgeItem` | Insert/upsert on globally unique `content_hash`; derives primary key `id` from the first 32 characters of that hash | Require server-derived owner; change conflict target to `(owner_id, content_hash)`; generate an independent collision-safe row ID (for example `randomUUID`) because identical content across owners currently collides on both the global hash and hash-derived primary key; never accept owner from input |
| `searchKnowledge` | Full-text/title search over all rows | Add mandatory owner predicate; legacy NULL excluded |
| `getKnowledgeSourceComparison` | Global aggregation/grouping by normalized title and source domain | Filter base rows by owner before aggregation |
| `getKnowledgeQualityReport` | Conflict self-join, stale scan, source aggregation, review queue and reliability subqueries | Scope both sides of joins and every correlated subquery to same owner |
| `listKnowledgeForReview` | All unverified rows | Add mandatory owner predicate |
| `manageKnowledge` | Four query branches for status and text search | Add mandatory owner predicate to every branch |
| `updateKnowledgeVerification` | Update by item ID and unverified status | Update by both ID and owner; ID alone is insufficient |
| Chat auto-learning | Calls `saveKnowledgeItem` for selected web snippets | Use authenticated owner context; remain disabled until then |

## Additional owner-bound surfaces

- `/api/knowledge/search`, `manage`, `compare`, `quality`, `review` GET/POST, and `learn` currently use the admin bearer token. Keep this boundary until owner-scoped SQL and route tests land.
- `/api/chat` must derive owner identity from a valid server-side session before retrieving or writing private Knowledge. A client-provided owner ID must never be trusted.
- Provider vault reads currently use `VEER_CLOUD_OWNER_ID || "primary"` from server environment. This is not yet tied to the authenticated session. Vault management routes must be audited before any owner-session access is exposed.
- Health currently calls provider-vault health and reports provider configuration metadata; review whether this leaks operational details before making it public in a multi-user deployment.

## Required migration and implementation order

1. Preparatory migration `web/server/migrations/001_add_knowledge_owner_id.sql` now adds nullable `owner_id` and an owner/created-time index idempotently. It does not assign legacy NULL rows or change existing query behavior. This migration has been committed but has NOT been applied to a live database.
2. Change row IDs from `hash.slice(0, 32)` to independent random IDs before enabling cross-owner duplicate storage; otherwise two owners with identical content still collide on the global primary key even after changing the content-hash constraint.
3. Replace global `UNIQUE(content_hash)` with an owner-scoped unique index/constraint. Preserve legacy rows safely and verify duplicate handling before dropping the old constraint.
4. Make owner ID a required server-side argument for every Knowledge read/write function. No default owner value inside the data layer.
5. Scope all SQL paths in the inventory, including joins and correlated subqueries. For comparison queries, both joined aliases must be constrained to the same owner.
6. Keep legacy NULL rows inaccessible to owner sessions. Any adoption must be a separate explicit operator action after confirming the database is dedicated to this private VEER instance.
7. Add route tests for anonymous denial, valid owner session, expired/revoked session, forged owner ID, and owner A/B isolation.
8. Add database integration tests covering save, dedupe, search, review, update, quality report, and source comparison.
9. Only after the above passes, switch normal chat retrieval and opt-in learning from admin bearer authorization to authenticated owner context.

## Acceptance rules

- No function that queries owner data may run without a server-derived owner ID.
- Every query and aggregation must filter by owner before returning or computing results.
- Two owners saving identical content must not collide, overwrite, or reveal each other's records.
- Legacy NULL rows remain admin-only.
- No login UI or owner-session Knowledge access until route and database integration tests pass.

## Verification status

The preparatory SQL migration is committed as `52606d3`. It has not been applied to a live database and is not yet used by application queries. This is a source audit, not a runtime test. No database migration has been applied and no live database integration test has been run. CI for the current branch head has not yet been verified.

## Step 10 implementation refinement (2026-11-29)

A fresh source-level call-site check confirmed that `index.ts` invokes all seven data-layer operations directly: `searchKnowledge`, `saveKnowledgeItem`, `getKnowledgeSourceComparison`, `getKnowledgeQualityReport`, `listKnowledgeForReview`, `manageKnowledge`, and `updateKnowledgeVerification`. All current Knowledge HTTP routes still authorize with `validKnowledgeToken`; the chat path uses that same admin token as its gate. None resolves the `veer_session` cookie to an owner identity.

The current `saveKnowledgeItem` also sets `id = hash.slice(0, 32)`. Therefore an owner-scoped unique constraint alone is insufficient: identical content saved by two different owners would still collide on the table's global `id` primary key. The implementation must change both row-ID generation and the content-hash uniqueness strategy before cross-owner storage is enabled. This is a source inspection finding, not a database runtime test.


## Step 12 implementation note (2026-11-29)

Added an owner-scoped write/search path in `knowledge.ts`:
- `saveOwnerKnowledgeItem(ownerId, input)` requires a non-empty server-supplied owner ID, generates an independent UUID row ID, and upserts on `(owner_id, content_hash)`.
- `searchOwnerKnowledge(ownerId, query)` requires owner ID and includes `owner_id = ownerId` in the SQL predicate. Legacy NULL-owner rows are not returned.
- `ensureKnowledgeTable` now adds the nullable owner_id column idempotently for fresh and legacy tables.
- Added migration `002_owner_scoped_knowledge_dedupe.sql`: drops the old table-level unique constraint on content_hash and creates a partial unique index for non-NULL owner IDs. Migration 001 must be applied first.

Safety boundary: these new functions are not yet wired to HTTP routes or chat. The new save path requires migration 002 to have been applied; until then its ON CONFLICT target is not backed by the matching index and must not be exposed. Existing admin bearer routes continue using legacy global functions. Owner-scoped review, update, comparison, quality-report SQL, provider vault scoping, route authorization and live database integration tests remain outstanding. No migration has been applied to a live database.


### Step 13 implementation note (2026-11-29)

Added additive owner-scoped review/report functions in `knowledge.ts`:
- `listOwnerKnowledgeForReview(ownerId)` filters the review list by owner.
- `manageOwnerKnowledge(ownerId, input)` puts the owner predicate outside status/search OR branches.
- `updateOwnerKnowledgeVerification(ownerId, id, status)` updates only a matching owner's unverified row and accepts UUID-shaped IDs.
- `getOwnerKnowledgeSourceComparison(ownerId)` filters rows before aggregation.
- `getOwnerKnowledgeQualityReport(ownerId)` builds an owner-filtered CTE for every query; conflict joins and correlated source-count subqueries read only that CTE.

Validation tests cover missing owner context, malformed IDs, and invalid management filters. These remain additive functions and are not wired to routes. They require the owner_id column migration before database use. No live database integration test or CI run has verified the SQL. Existing admin/global functions and routes remain unchanged pending an atomic route/data-layer transition.


## Step 14 route authorization and migration gate (2026-11-29)

A fresh inspection of `web/server/src/index.ts` shows that the owner-specific Knowledge operations are now wired into the existing API routes:
- `GET /api/knowledge/search` → `searchOwnerKnowledge(ownerId, ...)`
- `GET /api/knowledge/manage` → `manageOwnerKnowledge(ownerId, ...)`
- `GET /api/knowledge/compare` → `getOwnerKnowledgeSourceComparison(ownerId)`
- `GET /api/knowledge/quality` → `getOwnerKnowledgeQualityReport(ownerId)`
- `GET /api/knowledge/review` → `listOwnerKnowledgeForReview(ownerId)`
- `POST /api/knowledge/review` → `updateOwnerKnowledgeVerification(ownerId, ...)`
- `POST /api/knowledge/learn` → `saveOwnerKnowledgeItem(ownerId, ...)`

The routes derive owner identity from the HttpOnly session cookie through the server-side session store. The separate administrator bearer credential remains a legacy/global admin path; it is not converted into an owner ID. Anonymous requests are rejected by the Knowledge routes.

Step 14 hardening:
- Owner-session POST requests to `/api/knowledge/review` and `/api/knowledge/learn` now require the exact configured application Origin. The administrator bearer path remains available for non-browser/admin clients.
- Owner-scoped Knowledge writes are disabled by default until migration 002 is applied and verified. Set `VEER_OWNER_KNOWLEDGE_WRITES_ENABLED=true` only after applying migrations 001 and 002 and confirming the partial unique index exists. This gate also prevents owner chat auto-learning from writing before migration readiness.
- Owner search/review/report reads remain owner-filtered; legacy NULL-owner records remain excluded from owner queries.

Important operational note: migration 002 has not been applied to a live database in this work session. Therefore the owner write gate must remain unset/false. Do not enable owner writes until a database operator applies both migrations and verifies `veer_knowledge_owner_content_hash_uidx`.

Remaining verification:
- Route-level HTTP tests are still needed for anonymous denial, valid owner session, expired/revoked session, forged owner IDs, wrong/missing Origin on owner mutations, and two-owner isolation.
- Database integration tests are still needed for save/dedupe/search/review/update/quality/comparison across two owners.
- Provider-vault management routes and the owner identity flow for all provider credential operations still need a separate complete audit.
- No live migration, live DB integration test, or CI result is claimed by this step.


## Step 15 authorization-policy tests (2026-11-29)

Added a shared, testable owner-mutation Origin policy in `web/server/src/ownerContext.ts` and used it in both owner-cookie mutation routes:
- `POST /api/knowledge/review`
- `POST /api/knowledge/learn`

Added tests in `web/server/test/owner-context.test.js` for:
- Exact configured Origin accepted for owner mutations.
- Missing or attacker-controlled Origin rejected for owner mutations.
- Owner resolver obtains identity only from the session cookie and server-side lookup; no request-body/query owner ID is accepted.
- The owner-only Origin policy does not impose a cookie-origin requirement on the separate administrator bearer path.

Test scope is deliberately described as authorization-policy/helper coverage, **not full HTTP route integration**. The current server module creates and listens on its HTTP server at import time, and its database/provider dependencies are not injected; a proper route integration harness requires extracting an injectable request handler/server factory. No two-owner database isolation test has been run.

Still outstanding:
- Extract an injectable HTTP handler and add real HTTP tests for anonymous 401, valid/expired/revoked sessions, Origin enforcement, write-gate behavior, and admin-token separation.
- Add two-owner Postgres integration tests for every owner-scoped query and write.
- Run server build and test suite in CI or a verified local environment.
- Apply and verify migrations 001 and 002 before enabling owner Knowledge writes.


## Step 16 migration compatibility fix (2026-11-29)

A migration/application mismatch was found before applying migration 002: the migration removed the global `content_hash` unique constraint, while the legacy administrator save function still used `ON CONFLICT (content_hash)`. That conflict target would no longer be backed by a matching unique constraint/index after migration 002.

Fixed before any live migration:
- Migration 002 now creates a partial unique index for legacy NULL-owner records: `veer_knowledge_legacy_content_hash_uidx` on `content_hash` where `owner_id IS NULL`.
- It also retains the owner partial unique index: `veer_knowledge_owner_content_hash_uidx` on `(owner_id, content_hash)` where `owner_id IS NOT NULL`.
- The legacy admin upsert now uses the matching predicate `ON CONFLICT (content_hash) WHERE owner_id IS NULL`, so admin records remain deduplicated without blocking identical content in different owner namespaces.
- Added a static regression test that checks the SQL conflict predicate matches both partial indexes.

This is a source/migration consistency fix only. Migration 002 has not been applied to a live database, and no PostgreSQL execution or two-owner integration test is claimed.


## Step 17 anonymous HTTP route regression tests (2026-11-29)

Added `web/server/test/knowledge-route-auth.test.js`. The test launches the built VEER HTTP server with database credentials and the administrator token unset, then checks that all seven Knowledge endpoints reject anonymous requests with HTTP 401:
- GET search, manage, compare, quality, and review.
- POST review and learn, including a forged `ownerId` in the request body.
- A search request with a forged query owner ID and an invalid session cookie.

This is real HTTP-level coverage for anonymous denial and client-supplied identity spoofing. It does **not** yet test valid owner sessions, expiry/revocation, wrong Origin under an authenticated owner session, or two-owner database isolation. The test has been committed but has not been executed in this session; it requires the server build first. Live database migrations remain unapplied and owner writes must remain disabled.


## Step 18 centralized Knowledge route authorization (2026-11-29)

Added `web/server/src/knowledgeRouteAuth.ts` with an injectable `resolveKnowledgeRouteAccess` policy. It resolves the owner only through the HttpOnly cookie and server-side session lookup; it returns a distinct `legacy-admin` scope only when the administrator-token validator accepts the bearer header. Client-supplied owner IDs are not part of the function signature.

All seven Knowledge HTTP routes now use this shared policy rather than repeating cookie/session and administrator-token decisions:
- Search, manage, compare, quality, review list.
- Review status mutation and manual learn/save.

Added tests to `web/server/test/knowledge-route-auth.test.js` for valid owner identity, expired session denial, revoked/missing session denial, separate administrator scope, forged owner ID resistance, and distinct owner identities from two session lookups. The existing anonymous HTTP subprocess test remains in that file.

Verification limitation: these tests are committed but have not been run here. The server TypeScript build and full test suite remain unverified; no CI run is available for the latest commit. The two-owner test exercises the authorization resolver with injected session records, **not** PostgreSQL row-level isolation. Live migrations 001/002 remain unapplied, and owner writes must stay disabled until database verification.

## Step 19 — migration safety regression coverage (2026-11-29)

- Added `web/server/test/knowledge-migrations.test.js` to assert that migration 001 adds nullable `owner_id`, leaves legacy rows unadopted, and does not drop existing uniqueness.
- Added static checks that migration 002 runs transactionally, verifies the `content_hash` column, replaces the old single-column unique constraint, and creates separate partial unique indexes for legacy NULL-owner rows and authenticated owners.
- Added a regression check that the SQL conflict-target predicates match the two application upserts, plus a guard check that owner writes remain behind `VEER_OWNER_KNOWLEDGE_WRITES_ENABLED`.
- These are source-level migration contract tests, not PostgreSQL execution tests. No live database was available in this step; neither migration has been applied or validated against a real PostgreSQL instance.
- The server test script runs the TypeScript build before `node --test`, but this step did not execute the build or test suite. No passing build/test/CI result is claimed.
- Owner writes must remain disabled until migrations 001 and 002 are applied in a controlled environment and PostgreSQL integration tests verify two-owner isolation, duplicate handling, review/update paths, comparison, and quality-report queries.
