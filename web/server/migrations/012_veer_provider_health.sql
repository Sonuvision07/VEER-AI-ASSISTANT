-- VEER Phase 11 / Step 12
-- Run once against the same PostgreSQL database used by DATABASE_URL.
-- Health state contains no provider credentials or user prompts.
CREATE TABLE IF NOT EXISTS veer_provider_health (
  owner_id text NOT NULL,
  provider_id text NOT NULL CHECK (provider_id IN ('gemini','groq','openrouter','openai','xai')),
  failure_count integer NOT NULL DEFAULT 0 CHECK (failure_count >= 0),
  opened_at timestamptz NULL,
  probe_in_flight boolean NOT NULL DEFAULT false,
  last_failure_at timestamptz NULL,
  last_success_at timestamptz NULL,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (owner_id, provider_id)
);

CREATE INDEX IF NOT EXISTS veer_provider_health_updated_at_idx
  ON veer_provider_health (updated_at);
