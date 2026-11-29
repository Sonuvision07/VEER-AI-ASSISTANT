import { createHash } from "node:crypto";
import { getDatabase } from "./cloudTaskStore.js";

const MAX_TOPIC = 240;
const MAX_SUMMARY = 8_000;
const MAX_SOURCES = 5;
const MAX_SOURCE_TITLE = 300;
const MAX_SOURCE_URL = 2_048;
const MAX_SOURCE_SNIPPET = 2_000;
const MAX_CONFIDENCE = 1;
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export class KnowledgeStoreError extends Error {
  constructor(message, status = 400) { super(message); this.status = status; }
}

function safeSource(source) {
  if (!source || typeof source !== "object" || Array.isArray(source) ||
      typeof source.title !== "string" || typeof source.url !== "string") {
    throw new KnowledgeStoreError("Each knowledge source needs a title and URL");
  }
  let url;
  try { url = new URL(source.url); } catch { throw new KnowledgeStoreError("Knowledge source URL is invalid"); }
  if (!["https:", "http:"].includes(url.protocol) || url.username || url.password) {
    throw new KnowledgeStoreError("Knowledge source URL is not permitted");
  }
  return {
    title: source.title.trim().slice(0, MAX_SOURCE_TITLE),
    url: url.href.slice(0, MAX_SOURCE_URL),
    snippet: typeof source.snippet === "string" ? source.snippet.slice(0, MAX_SOURCE_SNIPPET) : "",
    publishedAt: typeof source.publishedAt === "string" ? source.publishedAt.slice(0, 80) : null,
    retrievedAt: typeof source.retrievedAt === "string" ? source.retrievedAt.slice(0, 80) : new Date().toISOString(),
  };
}

export function validateKnowledgeRecord(body) {
  if (!body || typeof body !== "object" || Array.isArray(body) ||
      Object.keys(body).some((key) => !["topic", "summary", "sources", "confidence", "review_days"].includes(key))) {
    throw new KnowledgeStoreError("Knowledge record has unsupported fields");
  }
  if (typeof body.topic !== "string" || !body.topic.trim() || body.topic.trim().length > MAX_TOPIC) {
    throw new KnowledgeStoreError("Knowledge topic must contain 1 to 240 characters");
  }
  if (typeof body.summary !== "string" || !body.summary.trim() || body.summary.trim().length > MAX_SUMMARY) {
    throw new KnowledgeStoreError("Knowledge summary must contain 1 to 8000 characters");
  }
  if (!Array.isArray(body.sources) || body.sources.length < 1 || body.sources.length > MAX_SOURCES) {
    throw new KnowledgeStoreError("Knowledge needs 1 to 5 cited sources");
  }
  const confidence = body.confidence === undefined ? 0.5 : body.confidence;
  if (typeof confidence !== "number" || !Number.isFinite(confidence) || confidence < 0 || confidence > MAX_CONFIDENCE) {
    throw new KnowledgeStoreError("Knowledge confidence must be between 0 and 1");
  }
  const reviewDays = body.review_days === undefined ? 30 : body.review_days;
  if (!Number.isInteger(reviewDays) || reviewDays < 1 || reviewDays > 365) {
    throw new KnowledgeStoreError("review_days must be from 1 to 365");
  }
  const topic = body.topic.trim().replace(/\s+/g, " ");
  const summary = body.summary.trim();
  const sources = body.sources.map(safeSource);
  const canonical = JSON.stringify({ topic: topic.toLowerCase(), summary: summary.toLowerCase(), sources: sources.map(s => s.url).sort() });
  return {
    topic, summary, sources, confidence, reviewDays,
    contentHash: createHash("sha256").update(canonical, "utf8").digest("hex"),
  };
}

export async function ensureKnowledgeSchema(sql) {
  await sql`CREATE TABLE IF NOT EXISTS veer_knowledge (
    knowledge_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner TEXT NOT NULL,
    topic TEXT NOT NULL,
    summary TEXT NOT NULL,
    sources JSONB NOT NULL,
    confidence DOUBLE PRECISION NOT NULL CHECK (confidence >= 0 AND confidence <= 1),
    content_hash CHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_verified_at TIMESTAMPTZ,
    review_after TIMESTAMPTZ NOT NULL,
    review_status TEXT NOT NULL DEFAULT 'needs_review',
    UNIQUE(owner, content_hash)
  )`;
  // Migrate existing installations safely. Search snippets and AI synthesis are
  // evidence, not human verification; old records therefore require review too.
  await sql`ALTER TABLE veer_knowledge ADD COLUMN IF NOT EXISTS review_status TEXT NOT NULL DEFAULT 'needs_review'`;
  await sql`CREATE TABLE IF NOT EXISTS veer_schema_migrations (
    migration_id TEXT PRIMARY KEY,
    applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
  )`;
  const migration = await sql`INSERT INTO veer_schema_migrations(migration_id)
    VALUES('knowledge_review_status_v1') ON CONFLICT DO NOTHING RETURNING migration_id`;
  if (migration.length) {
    await sql`ALTER TABLE veer_knowledge ALTER COLUMN last_verified_at DROP NOT NULL`;
    await sql`UPDATE veer_knowledge SET last_verified_at = NULL WHERE review_status = 'needs_review'`;
  }
  await sql`CREATE INDEX IF NOT EXISTS veer_knowledge_owner_updated_idx ON veer_knowledge(owner, updated_at DESC)`;
  await sql`CREATE INDEX IF NOT EXISTS veer_knowledge_search_idx ON veer_knowledge USING GIN (to_tsvector('simple', topic || ' ' || summary))`;
}

export async function saveKnowledge(owner, body, { sql = getDatabase(), now = () => new Date() } = {}) {
  if (typeof owner !== "string" || !owner.trim() || owner.length > 200) {
    throw new KnowledgeStoreError("Knowledge owner is invalid", 401);
  }
  const record = validateKnowledgeRecord(body);
  await ensureKnowledgeSchema(sql);
  const reviewAfter = new Date(now().getTime() + record.reviewDays * 24 * 60 * 60 * 1000).toISOString();
  const rows = await sql`
    INSERT INTO veer_knowledge
      (owner, topic, summary, sources, confidence, content_hash, created_at, updated_at, last_verified_at, review_after, review_status)
    VALUES
      (${owner}, ${record.topic}, ${record.summary}, ${JSON.stringify(record.sources)}::jsonb,
       ${record.confidence}, ${record.contentHash}, NOW(), NOW(), NULL, ${reviewAfter}, 'needs_review')
    ON CONFLICT (owner, content_hash) DO UPDATE SET
      topic = EXCLUDED.topic, summary = EXCLUDED.summary, sources = EXCLUDED.sources,
      confidence = EXCLUDED.confidence, updated_at = NOW(), last_verified_at = NULL,
      review_after = EXCLUDED.review_after, review_status = 'needs_review'
    RETURNING knowledge_id, topic, summary, sources, confidence, created_at, updated_at,
              last_verified_at, review_after, review_status
  `;
  return rows[0] || null;
}

export async function retrieveKnowledge(owner, query, { sql = getDatabase(), limit = 5 } = {}) {
  if (typeof owner !== "string" || !owner.trim() || owner.length > 200) {
    throw new KnowledgeStoreError("Knowledge owner is invalid", 401);
  }
  if (typeof query !== "string" || !query.trim() || query.trim().length > 500) {
    throw new KnowledgeStoreError("Knowledge query must contain 1 to 500 characters");
  }
  if (!Number.isInteger(limit) || limit < 1 || limit > 5) {
    throw new KnowledgeStoreError("Knowledge limit must be from 1 to 5");
  }
  await ensureKnowledgeSchema(sql);
  const searchQuery = query.trim().replace(/\s+/g, " OR ");
  const rows = await sql`
    SELECT knowledge_id, topic, summary, sources, confidence, created_at, updated_at,
           last_verified_at, review_after, review_status, (review_after <= NOW()) AS stale,
           ts_rank_cd(
             to_tsvector('simple', topic || ' ' || summary),
             websearch_to_tsquery('simple', ${searchQuery})
           ) AS relevance
    FROM veer_knowledge
    WHERE owner = ${owner}
      AND to_tsvector('simple', topic || ' ' || summary)
          @@ websearch_to_tsquery('simple', ${searchQuery})
    ORDER BY CASE WHEN review_status = 'verified' THEN 0 ELSE 1 END ASC,
             stale ASC, relevance DESC, confidence DESC, updated_at DESC
    LIMIT ${limit}
  `;
  return rows;
}

export async function deleteKnowledge(owner, knowledgeId, { sql = getDatabase() } = {}) {
  if (typeof owner !== "string" || !owner.trim() || owner.length > 200) {
    throw new KnowledgeStoreError("Knowledge owner is invalid", 401);
  }
  if (typeof knowledgeId !== "string" || !UUID_PATTERN.test(knowledgeId)) {
    throw new KnowledgeStoreError("Knowledge ID is invalid");
  }
  await ensureKnowledgeSchema(sql);
  const rows = await sql`DELETE FROM veer_knowledge WHERE owner = ${owner} AND knowledge_id = ${knowledgeId} RETURNING knowledge_id`;
  return rows.length > 0;
}

export async function listKnowledge(owner, { sql = getDatabase(), limit = 20 } = {}) {
  if (typeof owner !== "string" || !owner.trim() || owner.length > 200) throw new KnowledgeStoreError("Knowledge owner is invalid", 401);
  if (!Number.isInteger(limit) || limit < 1 || limit > 20) throw new KnowledgeStoreError("Knowledge list limit must be from 1 to 20");
  await ensureKnowledgeSchema(sql);
  return sql`SELECT knowledge_id, topic, summary, sources, confidence, created_at, updated_at,
      last_verified_at, review_after, review_status, (review_after <= NOW()) AS stale
    FROM veer_knowledge WHERE owner=${owner} ORDER BY updated_at DESC LIMIT ${limit}`;
}

export async function updateKnowledgeReview(owner, knowledgeId, reviewStatus, { sql = getDatabase() } = {}) {
  if (typeof owner !== "string" || !owner.trim() || owner.length > 200) {
    throw new KnowledgeStoreError("Knowledge owner is invalid", 401);
  }
  if (typeof knowledgeId !== "string" || !UUID_PATTERN.test(knowledgeId)) {
    throw new KnowledgeStoreError("Knowledge ID is invalid");
  }
  if (reviewStatus !== "verified" && reviewStatus !== "needs_review") {
    throw new KnowledgeStoreError("Review status must be verified or needs_review");
  }
  await ensureKnowledgeSchema(sql);
  const rows = reviewStatus === "verified"
    ? await sql`UPDATE veer_knowledge SET review_status = 'verified', last_verified_at = NOW(),
        review_after = NOW() + INTERVAL '30 days', updated_at = NOW()
        WHERE owner = ${owner} AND knowledge_id = ${knowledgeId}
        RETURNING knowledge_id, topic, review_status, last_verified_at, review_after`
    : await sql`UPDATE veer_knowledge SET review_status = 'needs_review', last_verified_at = NULL, updated_at = NOW()
        WHERE owner = ${owner} AND knowledge_id = ${knowledgeId}
        RETURNING knowledge_id, topic, review_status, last_verified_at, review_after`;
  return rows[0] || null;
}
