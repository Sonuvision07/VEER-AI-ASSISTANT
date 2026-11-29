-- VEER Phase 11 / Step 13
-- Persistent, owner-scoped knowledge. Only explicitly verified items are
-- returned by default search; unverified items remain reviewable separately.
CREATE TABLE IF NOT EXISTS veer_knowledge (
  id bigserial PRIMARY KEY,
  owner_id text NOT NULL,
  fingerprint char(64) NOT NULL,
  title varchar(240) NOT NULL,
  content text NOT NULL CHECK (length(content) BETWEEN 12 AND 12000),
  source_type varchar(40) NOT NULL DEFAULT 'user',
  source_ref varchar(500),
  tags text[] NOT NULL DEFAULT '{}',
  status text NOT NULL DEFAULT 'unverified'
    CHECK (status IN ('unverified','verified','rejected')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (owner_id, fingerprint)
);

CREATE INDEX IF NOT EXISTS veer_knowledge_owner_status_updated_idx
  ON veer_knowledge (owner_id, status, updated_at DESC);
CREATE INDEX IF NOT EXISTS veer_knowledge_search_idx
  ON veer_knowledge USING GIN (
    to_tsvector('simple', title || ' ' || content || ' ' || array_to_string(tags, ' '))
  );
