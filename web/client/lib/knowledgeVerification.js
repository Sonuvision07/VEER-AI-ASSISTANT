import { getDatabase } from "./cloudTaskStore.js";
import { searchWeb } from "./researchSearch.js";
import { ensureKnowledgeSchema } from "./knowledgeStore.js";

const MAX_EVIDENCE = 5;
const VERDICTS = new Set(["supported", "refuted", "mixed", "inconclusive"]);

export class KnowledgeVerificationError extends Error {
  constructor(message, status = 400) {
    super(message);
    this.status = status;
  }
}

function validOwner(owner) {
  if (typeof owner !== "string" || !owner.trim() || owner.length > 200) {
    throw new KnowledgeVerificationError("Knowledge owner is invalid", 401);
  }
}

function validKnowledgeId(id) {
  if (typeof id !== "string" || !/^[0-9a-f-]{36}$/i.test(id)) {
    throw new KnowledgeVerificationError("Knowledge ID is invalid");
  }
}

function isPrivateEvidenceHost(hostname) {
  const host = hostname.toLowerCase().replace(/\\.$/, "").replace(/^\\[|\\]$/g, "");
  if (host === "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
      host.endsWith(".internal") || host.endsWith(".onion")) return true;
  if (host.includes(":")) {
    if (host === "::" || host === "::1" || /^(fc|fd)/i.test(host) ||
        /^fe[89ab]/i.test(host) || host.startsWith("::ffff:")) return true;
    return false;
  }
  const octets = host.split(".");
  if (octets.length !== 4 || octets.some(part => !/^\\d{1,3}$/.test(part))) return false;
  const [a, b] = octets.map(Number);
  if (octets.some(part => Number(part) > 255)) return true;
  return a === 0 || a === 10 || a === 127 || a >= 224 ||
    (a === 169 && b === 254) || (a === 172 && b >= 16 && b <= 31) ||
    (a === 192 && b === 168);
}

function normalizeEvidence(results) {
  if (!Array.isArray(results)) return [];
  return results.slice(0, MAX_EVIDENCE).flatMap(item => {
    if (!item || typeof item.title !== "string" || typeof item.url !== "string" ||
        typeof item.snippet !== "string" || !item.snippet.trim()) return [];
    let url;
    try { url = new URL(item.url); } catch { return []; }
    if (!["https:", "http:"].includes(url.protocol) || url.username || url.password ||
        isPrivateEvidenceHost(url.hostname)) return [];
    return [{
      title: item.title.slice(0, 300),
      url: url.href.slice(0, 2048),
      snippet: item.snippet.slice(0, 1800),
      publishedAt: typeof item.publishedAt === "string" ? item.publishedAt.slice(0, 80) : null,
    }];
  });
}

function validateEvaluation(value) {
  if (!value || typeof value !== "object" || Array.isArray(value) ||
      !VERDICTS.has(value.verdict) ||
      typeof value.confidence !== "number" || !Number.isFinite(value.confidence) ||
      value.confidence < 0 || value.confidence > 1 ||
      typeof value.rationale !== "string" || !value.rationale.trim()) {
    throw new KnowledgeVerificationError("Verifier returned an invalid evaluation", 502);
  }
  return {
    verdict: value.verdict,
    confidence: value.confidence,
    rationale: value.rationale.trim().slice(0, 2000),
  };
}

export async function ensureVerificationSchema(sql) {
  await sql`CREATE TABLE IF NOT EXISTS veer_knowledge_verifications (
    verification_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner TEXT NOT NULL,
    knowledge_id UUID NOT NULL,
    verdict TEXT NOT NULL CHECK (verdict IN ('supported', 'refuted', 'mixed', 'inconclusive')),
    confidence DOUBLE PRECISION NOT NULL CHECK (confidence >= 0 AND confidence <= 1),
    rationale TEXT NOT NULL,
    evidence JSONB NOT NULL,
    checked_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
  )`;
  await sql`CREATE INDEX IF NOT EXISTS veer_knowledge_verifications_owner_idx
    ON veer_knowledge_verifications(owner, knowledge_id, checked_at DESC)`;
}

/**
 * Runs an explicit evidence review. It never edits the saved knowledge claim.
 * The evaluator must return a constrained verdict; raw search text is untrusted evidence.
 */
export async function verifyKnowledgeClaim({
  owner,
  knowledgeId,
  search = searchWeb,
  evaluateEvidence,
  sql = getDatabase(),
  now = () => new Date(),
} = {}) {
  validOwner(owner);
  validKnowledgeId(knowledgeId);
  if (typeof evaluateEvidence !== "function") {
    throw new KnowledgeVerificationError("An evidence evaluator is required", 503);
  }

  await ensureKnowledgeSchema(sql);
  const savedRows = await sql`SELECT knowledge_id, topic, summary FROM veer_knowledge
    WHERE owner = ${owner} AND knowledge_id = ${knowledgeId} LIMIT 1`;
  const record = savedRows[0];
  if (!record) throw new KnowledgeVerificationError("Knowledge record was not found", 404);
  if (typeof record.topic !== "string" || !record.topic.trim() ||
      typeof record.summary !== "string" || !record.summary.trim()) {
    throw new KnowledgeVerificationError("Knowledge topic and summary are invalid", 500);
  }
  const query = (record.topic.trim() + " " + record.summary.trim()).slice(0, 500);
  const searchResult = await search({ query, max_results: MAX_EVIDENCE });
  const evidence = normalizeEvidence(searchResult?.results);
  if (!evidence.length) {
    throw new KnowledgeVerificationError("No usable independent evidence was found", 502);
  }

  const evaluation = validateEvaluation(await evaluateEvidence({
    claim: { topic: record.topic, summary: record.summary },
    evidence,
  }));
  const checkedAt = now().toISOString();
  await ensureVerificationSchema(sql);
  const rows = await sql`
    INSERT INTO veer_knowledge_verifications
      (owner, knowledge_id, verdict, confidence, rationale, evidence, checked_at)
    VALUES
      (${owner}, ${record.knowledge_id}, ${evaluation.verdict}, ${evaluation.confidence},
       ${evaluation.rationale}, ${JSON.stringify(evidence)}::jsonb, ${checkedAt})
    RETURNING verification_id, knowledge_id, verdict, confidence, rationale, evidence, checked_at
  `;
  return rows[0] || null;
}

export async function listKnowledgeVerificationHistory(owner, knowledgeId, { sql = getDatabase(), limit = 10 } = {}) {
  validOwner(owner);
  validKnowledgeId(knowledgeId);
  if (!Number.isInteger(limit) || limit < 1 || limit > 50) {
    throw new KnowledgeVerificationError("History limit must be from 1 to 50");
  }
  await ensureVerificationSchema(sql);
  return sql`SELECT verification_id, knowledge_id, verdict, confidence, rationale, evidence, checked_at
    FROM veer_knowledge_verifications
    WHERE owner = ${owner} AND knowledge_id = ${knowledgeId}
    ORDER BY checked_at DESC LIMIT ${limit}`;
}
