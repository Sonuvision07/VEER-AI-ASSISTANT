-- Phase 11 / Step 12
-- Apply after 001_add_knowledge_owner_id.sql.
-- Keep legacy NULL-owner rows intact; only non-NULL owners participate in
-- the new uniqueness rule. Existing global content_hash uniqueness is removed
-- so identical content can be stored independently by separate owners.
BEGIN;

ALTER TABLE veer_knowledge_items
  ADD COLUMN IF NOT EXISTS owner_id TEXT;

DO $$
DECLARE constraint_row RECORD;
DECLARE content_hash_attnum SMALLINT;
BEGIN
  SELECT attnum INTO content_hash_attnum
  FROM pg_attribute
  WHERE attrelid = 'veer_knowledge_items'::regclass
    AND attname = 'content_hash'
    AND NOT attisdropped;

  IF content_hash_attnum IS NULL THEN
    RAISE EXCEPTION 'veer_knowledge_items.content_hash column is missing';
  END IF;

  FOR constraint_row IN
    SELECT conname
    FROM pg_constraint
    WHERE conrelid = 'veer_knowledge_items'::regclass
      AND contype = 'u'
      AND conkey = ARRAY[content_hash_attnum]
  LOOP
    EXECUTE format('ALTER TABLE veer_knowledge_items DROP CONSTRAINT %I', constraint_row.conname);
  END LOOP;
END $$;

-- Keep the legacy administrator namespace deduplicated separately. The
-- application must use the matching partial-index predicate in its upsert.
CREATE UNIQUE INDEX IF NOT EXISTS veer_knowledge_legacy_content_hash_uidx
  ON veer_knowledge_items (content_hash)
  WHERE owner_id IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS veer_knowledge_owner_content_hash_uidx
  ON veer_knowledge_items (owner_id, content_hash)
  WHERE owner_id IS NOT NULL;

COMMIT;
