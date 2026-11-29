import { randomUUID } from "node:crypto";
import { getDatabase } from "./cloudTaskStore.js";
import { ensureKnowledgeSchema } from "./knowledgeStore.js";
import { verifyKnowledgeClaim } from "./knowledgeVerification.js";
import { synthesizeResearch } from "./researchSynthesis.js";

/**
 * Evaluates an existing saved claim against newly searched evidence.
 * Synthesis must cite at least one supplied source; malformed model output fails closed.
 */
export async function evaluateSavedKnowledgeEvidence({ claim, evidence }, {
  synthesize = synthesizeResearch,
} = {}) {
  const result = await synthesize({
    query: "Evaluate this saved claim. Topic: " + claim.topic + "\nSaved claim: " + claim.summary +
      "\nReturn ONLY JSON with keys verdict (supported/refuted/mixed/inconclusive), confidence (0..1), rationale (string). " +
      "Use only the evidence and be conservative. Cite supporting evidence using [S1], [S2] markers.",
    sources: evidence,
  });
  if (!Array.isArray(result?.citations) || result.citations.length === 0) {
    throw new KnowledgeLearningSchedulerError("Evidence evaluator returned no source citations", 502);
  }
  const evidenceUrls = new Set((Array.isArray(evidence) ? evidence : [])
    .map(source => {
      try {
        const url = new URL(source?.url);
        return ["http:", "https:"].includes(url.protocol) && !url.username && !url.password
          ? url.href
          : null;
      } catch { return null; }
    })
    .filter(Boolean));
  const hasGroundedCitation = result.citations.some(citation => {
    try {
      const url = new URL(citation?.url);
      return ["http:", "https:"].includes(url.protocol) &&
        !url.username && !url.password && evidenceUrls.has(url.href);
    } catch { return false; }
  });
  if (!hasGroundedCitation) {
    throw new KnowledgeLearningSchedulerError("Evidence evaluator citations do not match supplied sources", 502);
  }
  const text = String(result.answer || "");
  const start = text.indexOf("{");
  const end = text.lastIndexOf("}");
  if (start < 0 || end <= start) {
    throw new KnowledgeLearningSchedulerError("Evidence evaluator returned malformed JSON", 502);
  }
  let parsed;
  try { parsed = JSON.parse(text.slice(start, end + 1)); }
  catch { throw new KnowledgeLearningSchedulerError("Evidence evaluator returned malformed JSON", 502); }
  if (!["supported", "refuted", "mixed", "inconclusive"].includes(parsed.verdict) ||
      typeof parsed.confidence !== "number" || !Number.isFinite(parsed.confidence) ||
      parsed.confidence < 0 || parsed.confidence > 1 ||
      typeof parsed.rationale !== "string" || !parsed.rationale.trim()) {
    throw new KnowledgeLearningSchedulerError("Evidence evaluator returned an invalid verdict", 502);
  }
  return {
    verdict: parsed.verdict,
    confidence: parsed.confidence,
    rationale: parsed.rationale.trim().slice(0, 2000),
  };
}


const MAX_BATCH = 50;
const DEFAULT_BATCH = 10;
const DEFAULT_REVIEW_DAYS = 30;
const MAX_REVIEW_DAYS = 365;

export class KnowledgeLearningSchedulerError extends Error {
  constructor(message, status = 400) {
    super(message);
    this.status = status;
  }
}

function validateOwner(owner) {
  if (typeof owner !== "string" || !owner.trim() || owner.length > 200) {
    throw new KnowledgeLearningSchedulerError("Knowledge owner is invalid", 401);
  }
}

function boundedInteger(value, fallback, min, max, label) {
  const selected = value === undefined ? fallback : value;
  if (!Number.isInteger(selected) || selected < min || selected > max) {
    throw new KnowledgeLearningSchedulerError(label + " must be from " + min + " to " + max);
  }
  return selected;
}

export async function ensureKnowledgeSchedulerSchema(sql) {
  await sql`CREATE TABLE IF NOT EXISTS veer_knowledge_review_leases (
    owner TEXT PRIMARY KEY,
    lease_token UUID NOT NULL,
    lease_until TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
  )`;
}

/**
 * Reviews only due records for one explicitly supplied owner.
 * The lease prevents overlapping scheduler invocations for that owner.
 * Successful reviews are audited by verifyKnowledgeClaim before the next
 * review_after date is advanced. Saved topic/summary content is never changed.
 */
export async function runKnowledgeLearningCycle({
  owner,
  evaluateEvidence,
  search,
  sql = getDatabase(),
  limit = DEFAULT_BATCH,
  reviewDays = DEFAULT_REVIEW_DAYS,
  now = () => new Date(),
  verify = verifyKnowledgeClaim,
} = {}) {
  validateOwner(owner);
  const batchSize = boundedInteger(limit, DEFAULT_BATCH, 1, MAX_BATCH, "Review batch limit");
  const intervalDays = boundedInteger(reviewDays, DEFAULT_REVIEW_DAYS, 1, MAX_REVIEW_DAYS, "Review interval");
  if (typeof evaluateEvidence !== "function") {
    return { status: "skipped_missing_evaluator", owner, selected: 0, reviewed: 0, failed: 0, results: [] };
  }

  await ensureKnowledgeSchema(sql);
  await ensureKnowledgeSchedulerSchema(sql);
  const token = randomUUID();
  const leaseRows = await sql`
    INSERT INTO veer_knowledge_review_leases (owner, lease_token, lease_until, created_at)
    VALUES (${owner}, ${token}, NOW() + INTERVAL '10 minutes', NOW())
    ON CONFLICT (owner) DO UPDATE SET
      lease_token = EXCLUDED.lease_token,
      lease_until = EXCLUDED.lease_until,
      created_at = NOW()
    WHERE veer_knowledge_review_leases.lease_until <= NOW()
    RETURNING lease_token
  `;
  if (!leaseRows.length) {
    return { status: "already_running", owner, selected: 0, reviewed: 0, failed: 0, results: [] };
  }

  const results = [];
  let cycleError;
  let leaseLost = false;
  try {
    const due = await sql`
      SELECT knowledge_id, topic, review_after
      FROM veer_knowledge
      WHERE owner = ${owner} AND review_after <= ${now().toISOString()}
      ORDER BY review_after ASC, knowledge_id ASC
      LIMIT ${batchSize}
    `;
    for (const record of due) {
      try {
        // Renew immediately before each record so a long batch does not let
        // its original lease expire and admit a concurrent scheduler run.
        const renewedLease = await sql`UPDATE veer_knowledge_review_leases
          SET lease_until = NOW() + INTERVAL '10 minutes'
          WHERE owner = ${owner} AND lease_token = ${token} AND lease_until > NOW()
          RETURNING lease_token`;
        if (!renewedLease.length) {
          leaseLost = true;
          throw new KnowledgeLearningSchedulerError("Knowledge review lease was lost", 409);
        }
        if (!record?.knowledge_id) throw new Error("Due knowledge record has no ID");
        const verification = await verify({
          owner,
          knowledgeId: record.knowledge_id,
          evaluateEvidence,
          ...(typeof search === "function" ? { search } : {}),
          sql,
          now,
        });
        if (!verification?.verification_id) {
          throw new Error("Verification did not return a saved audit record");
        }
        // Verification can take long enough for this lease to expire and be
        // acquired by another cycle. Re-check ownership before mutating the
        // saved knowledge review schedule.
        const confirmedLease = await sql`SELECT lease_token
          FROM veer_knowledge_review_leases
          WHERE owner = ${owner} AND lease_token = ${token} AND lease_until > NOW()`;
        if (!confirmedLease.length) {
          leaseLost = true;
          throw new KnowledgeLearningSchedulerError("Knowledge review lease was lost", 409);
        }
        await sql`
          UPDATE veer_knowledge
          SET last_verified_at = ${now().toISOString()},
              review_after = ${new Date(now().getTime() + intervalDays * 86400000).toISOString()}
          WHERE owner = ${owner} AND knowledge_id = ${record.knowledge_id}
        `;
        results.push({ knowledge_id: record.knowledge_id, status: "reviewed", verdict: verification.verdict });
      } catch {
        results.push({ knowledge_id: record?.knowledge_id ?? null, status: "failed" });
        // Once ownership is lost, do not attempt later records in this batch.
        if (leaseLost) break;
      }
    }
    const reviewed = results.filter(item => item.status === "reviewed").length;
    const failed = results.length - reviewed;
    return {
      status: failed ? "completed_with_errors" : "completed",
      owner,
      selected: due.length,
      reviewed,
      failed,
      results,
    };
  } catch (error) {
    cycleError = error;
    throw error;
  } finally {
    try {
      await sql`DELETE FROM veer_knowledge_review_leases
        WHERE owner = ${owner} AND lease_token = ${token}`;
    } catch (cleanupError) {
      // Preserve a primary cycle error; otherwise surface cleanup failure.
      if (!cycleError) throw cleanupError;
    }
  }
}
