-- VEER Phase 11 / Step 34
-- Structured, owner-scoped evidence records for knowledge review.
-- URLs are stored only; this migration/API never fetches arbitrary URLs.
CREATE TABLE IF NOT EXISTS veer_knowledge_evidence (
  evidence_id bigserial PRIMARY KEY,
  owner_id text NOT NULL,
  knowledge_id bigint NOT NULL, -- retain evidence history even if the knowledge row is later deleted
  source_url varchar(2000) NOT NULL,
  publisher varchar(240) NOT NULL,
  published_on date,
  accessed_at timestamptz NOT NULL DEFAULT now(),
  evidence_notes varchar(4000) NOT NULL,
  reviewer_decision text NOT NULL DEFAULT 'pending'
    CHECK (reviewer_decision IN ('pending','supports','does_not_support','unclear')),
  decision_note varchar(2000),
  actor text NOT NULL DEFAULT 'knowledge-review-api',
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS veer_knowledge_evidence_owner_item_created_idx
  ON veer_knowledge_evidence(owner_id, knowledge_id, created_at DESC);

CREATE OR REPLACE FUNCTION veer_reject_knowledge_evidence_mutation() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'veer_knowledge_evidence is append-only; create a new evidence review event'
    USING ERRCODE = '55000';
END;
$$;
DROP TRIGGER IF EXISTS veer_knowledge_evidence_immutable_trigger ON veer_knowledge_evidence;
CREATE TRIGGER veer_knowledge_evidence_immutable_trigger
BEFORE UPDATE OR DELETE ON veer_knowledge_evidence
FOR EACH ROW EXECUTE FUNCTION veer_reject_knowledge_evidence_mutation();
DROP TRIGGER IF EXISTS veer_knowledge_evidence_no_truncate_trigger ON veer_knowledge_evidence;
CREATE TRIGGER veer_knowledge_evidence_no_truncate_trigger
BEFORE TRUNCATE ON veer_knowledge_evidence
FOR EACH STATEMENT EXECUTE FUNCTION veer_reject_knowledge_evidence_mutation();

COMMENT ON TABLE veer_knowledge_evidence IS
  'Append-only source evidence and reviewer decisions. URLs are metadata only and are never fetched by this feature.';
