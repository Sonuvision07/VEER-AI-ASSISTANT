-- VEER Phase 11 / Step 32
-- Make audit snapshots append-only for normal application/database roles.
-- Existing audit rows remain readable; corrections must be represented by new events.
CREATE OR REPLACE FUNCTION veer_reject_knowledge_audit_mutation() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'veer_knowledge_audit is append-only; UPDATE and DELETE are prohibited'
    USING ERRCODE = '55000';
END;
$$;

DROP TRIGGER IF EXISTS veer_knowledge_audit_immutable_trigger ON veer_knowledge_audit;
CREATE TRIGGER veer_knowledge_audit_immutable_trigger
BEFORE UPDATE OR DELETE ON veer_knowledge_audit
FOR EACH ROW EXECUTE FUNCTION veer_reject_knowledge_audit_mutation();

-- Prevent TRUNCATE through a separate statement-level trigger.
DROP TRIGGER IF EXISTS veer_knowledge_audit_no_truncate_trigger ON veer_knowledge_audit;
CREATE TRIGGER veer_knowledge_audit_no_truncate_trigger
BEFORE TRUNCATE ON veer_knowledge_audit
FOR EACH STATEMENT EXECUTE FUNCTION veer_reject_knowledge_audit_mutation();

COMMENT ON TABLE veer_knowledge_audit IS
  'Append-only audit snapshots. UPDATE, DELETE and TRUNCATE are blocked by triggers; privileged database owners can still alter schema/triggers.';
