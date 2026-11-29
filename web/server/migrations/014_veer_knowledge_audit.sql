-- VEER Phase 11 / Step 28
-- Immutable audit snapshots for knowledge edits, status changes and deletions.
CREATE TABLE IF NOT EXISTS veer_knowledge_audit (
  audit_id bigserial PRIMARY KEY,
  owner_id text NOT NULL,
  knowledge_id bigint NOT NULL,
  action text NOT NULL CHECK (action IN ('updated','deleted')),
  old_record jsonb NOT NULL,
  new_record jsonb,
  actor text NOT NULL DEFAULT 'knowledge-review-api',
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS veer_knowledge_audit_owner_item_created_idx
  ON veer_knowledge_audit (owner_id, knowledge_id, created_at DESC);

CREATE OR REPLACE FUNCTION veer_capture_knowledge_audit() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'UPDATE' THEN
    IF OLD.title IS DISTINCT FROM NEW.title
       OR OLD.content IS DISTINCT FROM NEW.content
       OR OLD.status IS DISTINCT FROM NEW.status
       OR OLD.source_type IS DISTINCT FROM NEW.source_type
       OR OLD.source_ref IS DISTINCT FROM NEW.source_ref
       OR OLD.tags IS DISTINCT FROM NEW.tags THEN
      INSERT INTO veer_knowledge_audit(owner_id, knowledge_id, action, old_record, new_record)
      VALUES (
        OLD.owner_id, OLD.id, 'updated',
        jsonb_build_object('title',OLD.title,'content',OLD.content,'status',OLD.status,'source_type',OLD.source_type,'source_ref',OLD.source_ref,'tags',OLD.tags),
        jsonb_build_object('title',NEW.title,'content',NEW.content,'status',NEW.status,'source_type',NEW.source_type,'source_ref',NEW.source_ref,'tags',NEW.tags)
      );
    END IF;
    RETURN NEW;
  ELSIF TG_OP = 'DELETE' THEN
    INSERT INTO veer_knowledge_audit(owner_id, knowledge_id, action, old_record, new_record)
    VALUES (
      OLD.owner_id, OLD.id, 'deleted',
      jsonb_build_object('title',OLD.title,'content',OLD.content,'status',OLD.status,'source_type',OLD.source_type,'source_ref',OLD.source_ref,'tags',OLD.tags),
      NULL
    );
    RETURN OLD;
  END IF;
  RETURN NULL;
END;
$$;
DROP TRIGGER IF EXISTS veer_knowledge_audit_trigger ON veer_knowledge;
CREATE TRIGGER veer_knowledge_audit_trigger
AFTER UPDATE OR DELETE ON veer_knowledge
FOR EACH ROW EXECUTE FUNCTION veer_capture_knowledge_audit();
