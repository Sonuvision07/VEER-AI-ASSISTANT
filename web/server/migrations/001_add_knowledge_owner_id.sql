-- Phase 11 / Step 9 (preparatory only)
-- Adds the nullable ownership column without changing current query behavior.
-- Do NOT remove the existing global content_hash unique constraint here:
-- current application code still uses ON CONFLICT (content_hash).
-- The owner-scoped uniqueness switch must ship atomically with owner-aware
-- save/search/review SQL and route authorization in a later migration.
BEGIN;

ALTER TABLE veer_knowledge_items
  ADD COLUMN IF NOT EXISTS owner_id TEXT;

CREATE INDEX IF NOT EXISTS veer_knowledge_items_owner_created_idx
  ON veer_knowledge_items (owner_id, created_at DESC);

COMMIT;
