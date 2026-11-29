# VEER server database migrations

Migrations in this directory are ordered SQL files. They are currently reviewed/manual migrations; the server does not automatically discover or execute this directory.

## Applying a migration

1. Back up the target Postgres/Neon database.
2. Confirm the database URL points to the intended VEER instance.
3. Review the complete SQL file and its comments.
4. Apply it using the provider's SQL editor or a trusted PostgreSQL client.
5. Verify the resulting schema before deploying code that depends on it.
6. Record the migration filename, database/environment, timestamp, and operator in your deployment notes.

Do not paste database credentials into source control, chat, issue comments, or shell history.

## 001_add_knowledge_owner_id.sql

This migration is additive and intentionally conservative:

- Adds nullable `owner_id TEXT` to `veer_knowledge_items`.
- Adds an index on `(owner_id, created_at DESC)`.
- Does not assign existing rows to an owner. Existing rows remain `owner_id IS NULL`.
- Does not remove the current global unique constraint on `content_hash`, because the current application still uses `ON CONFLICT (content_hash)`.

This migration alone does not provide tenant isolation. Existing Knowledge SQL does not yet filter by owner, and Knowledge API routes still use the administrator bearer token. Do not enable owner-based Knowledge access merely because this migration has been applied.

## Before any owner-scoped code is enabled

A later reviewed migration must coordinate with application code to:

- Replace global content-hash deduplication with owner-scoped uniqueness.
- Ensure IDs cannot collide across owners or leak global duplicate existence.
- Scope every Knowledge read, write, update, review, aggregation, correlated subquery, backup, restore, and duplicate-link operation.
- Keep NULL-owner legacy rows admin-only until an operator explicitly confirms a dedicated single-owner database and approves adoption.
- Add integration tests for two distinct owners before deployment.

No migration should automatically claim NULL-owner records for the first account that logs in.
