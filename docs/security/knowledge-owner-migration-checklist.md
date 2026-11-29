# Knowledge ownership migration checklist

Status: Audit completed; implementation not yet enabled
Date: 2026-11-29
Branch: phase-11/owner-auth-architecture

## Current schema finding

The current `veer_knowledge_items` table has no `owner_id` column. Its `content_hash` is globally unique, and knowledge IDs are derived from that hash. This means the existing storage is shared/global, not tenant-isolated. Login sessions must not be treated as sufficient isolation until every database path is owner-scoped.

## Database operation inventory

The following operations in `web/server/src/knowledge.ts` access the global knowledge table and must be reviewed during the owner migration:

| Operation | Current behavior | Required owner treatment |
| --- | --- | --- |
| `saveKnowledgeItem` | Inserts/upserts by global content hash | Derive owner from authenticated session; owner-scoped dedupe; never accept owner from request |
| `searchKnowledge` | Full-text/title search across all rows | Filter by authenticated owner |
| `getKnowledgeSourceComparison` | Aggregates all records by normalized title | Filter both source rows and aggregates by owner |
| `getKnowledgeQualityReport` | Conflict, stale, comparison, review and reliability queries | Scope every base query and correlated subquery by owner |
| `listKnowledgeForReview` | Lists unverified rows globally | Owner filter |
| `manageKnowledge` | Searches/lists rows globally | Owner filter in every branch |
| `updateKnowledgeVerification` | Updates by ID and status | Update only matching owner and ID |
| `claimDueKnowledgeItems` | Claims due rows globally | Owner scope or explicit admin-only worker policy |
| `recordKnowledgeRefreshFailure` | Updates by ID | Owner scope or explicit admin-only worker policy |
| `getKnowledgeBackupPage` | Counts and exports all rows | Owner-scoped export; admin-only legacy export |
| `restoreKnowledgeBackupItems` | Inserts imported rows globally | Attach server-derived owner; preserve safe additive semantics |
| `restoreKnowledgeDuplicateLinks` | Reads/links rows globally | Both endpoints of link must have same owner |
| `recordKnowledgeRestoreAudit` / `listKnowledgeRestoreAudits` | Restore audit records are global | Add owner scope or keep strictly admin-only |

The helper `ensureKnowledgeTable` currently creates the table with a global unique constraint on `content_hash`. Migration must replace this with a composite owner/hash uniqueness rule only after duplicate data and legacy rows have been reviewed.

## Safe migration sequence

1. Add nullable `owner_id` without assigning existing rows to an owner.
2. Add a non-unique owner lookup index.
3. Deploy code that writes new rows with the server-derived owner ID only.
4. Add owner predicates to every read, update, delete, aggregate, correlated subquery, dedupe, and restore path.
5. Add an owner-scoped unique index on `(owner_id, content_hash)` for non-null owners; retain a separate admin-only path for legacy NULL rows.
6. Verify duplicate IDs are not derived solely from a globally shared hash. Use owner-scoped identity or a surrogate ID before enabling cross-owner writes.
7. Keep NULL-owner legacy rows admin-only until an operator explicitly confirms the database is dedicated to one private VEER instance and performs a documented adoption.
8. Add integration tests with two synthetic owners proving no cross-owner reads, updates, deduplication, aggregates, restore links, or exports.
9. Only after those tests pass, allow authenticated chat to retrieve or auto-learn owner knowledge.

## Important route findings

The current `/api/knowledge/*` endpoints are guarded by the shared administrator bearer token. The owner session endpoints exist, but the owner session identity is not yet consumed by Knowledge routes or chat. The chat route only reads shared knowledge when the admin bearer token is present; ordinary chat currently gets no saved Knowledge context. This is intentionally fail-closed.

Provider credential vault routes must be separately inventoried and protected before any browser login UI is considered complete.

## Acceptance criteria

- The owner ID comes only from a validated server-side session, never from client JSON, query strings, or headers.
- Every knowledge SQL query and correlated subquery is owner-scoped or explicitly admin-only.
- Legacy NULL-owner rows are never implicitly assigned to the first person who logs in.
- Global unique hashes cannot cause cross-owner updates or existence leaks.
- Automated integration tests prove isolation for at least two owners.
- No claim of complete private Knowledge access is made until the above criteria pass.

## Current status

This file is an audit and implementation checklist, not a migration. No database schema, route authorization, or live database behavior was changed by adding it.
