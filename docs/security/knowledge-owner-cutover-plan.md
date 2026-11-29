# Knowledge owner-scoped storage cutover

Status: design only. Do not execute a schema cutover from this document.

## Current verified state

- `veer_knowledge_items.owner_id` is nullable and migration 001 adds an index.
- Existing rows remain `owner_id IS NULL`.
- The table still has a global unique constraint on `content_hash`.
- The legacy `saveKnowledgeItem` path still uses `ON CONFLICT (content_hash)`.
- `saveOwnerKnowledgeItem` uses the partial conflict target `(owner_id, content_hash) WHERE owner_id IS NOT NULL`.
- Owner-scoped write/search helpers exist, but current API routes still call legacy shared helpers behind the administrator bearer token.
- Review, quality, comparison, and verification helpers are not owner-scoped.

## Why migration 002 must wait

Dropping the global `content_hash` constraint before removing every legacy `ON CONFLICT (content_hash)` call can break writes. Keeping the global constraint means one owner's content hash can still block another owner, even though the owner-scoped partial index exists. Therefore schema and application code must switch atomically.

## Required atomic cutover

1. Inventory every caller and SQL path: chat retrieval, automatic learning, save, search, comparison, quality reports and their correlated subqueries, review list, status update, scheduled refresh/claim/retry, backup/restore, duplicate relationships, and provider-vault access.
2. Resolve `owner_id` only from a verified server session. Never accept it from query, body, or client-supplied headers.
3. Implement owner-scoped versions of all user-facing reads and writes. Every base table and correlated subquery must constrain the same owner.
4. Preserve administrator-only access to legacy `NULL` rows; do not silently assign old rows to the configured owner.
5. Replace global hash conflict behavior with owner-scoped identity and uniqueness. Use a partial unique index for non-NULL owners and retain a deliberate legacy NULL-row policy.
6. Remove or explicitly isolate every legacy global write path before dropping the global unique constraint.
7. Apply the schema change in a reviewed migration in the same release as the compatible application code. Include a rollback plan and database backup.
8. Add integration tests using two distinct owners with identical content hashes. Prove that each owner can save, search, review, update, and delete only their own rows; prove neither can infer the other's records through counts, conflicts, or reports.
9. Add tests proving legacy NULL rows remain invisible to normal owner sessions and remain accessible only through the administrator path.
10. Only after all checks pass, enable owner-session Knowledge retrieval and auto-learning in chat.

## Release gate

Do not enable owner Knowledge API routes, owner auto-learning, or execute the global-constraint migration until the full inventory and two-owner database integration tests pass. Unit tests of helper validation are not evidence of database isolation.
