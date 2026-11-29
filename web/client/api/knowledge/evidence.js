import { getDatabase, sendJson } from "../../lib/cloudTaskStore.js";
import { authenticateKnowledgeReview, parseKnowledgeId, parseKnowledgeLimit } from "../../lib/knowledgeReview.js";

export const config = { api: { bodyParser: { sizeLimit: "12kb" } } };

function parseBody(body) {
  if (typeof body === "string") { try { body = JSON.parse(body); } catch { return null; } }
  return body && typeof body === "object" && !Array.isArray(body) ? body : null;
}
function cleanString(value, max, min = 1) {
  if (typeof value !== "string") return null;
  const text = value.trim();
  return text.length >= min && text.length <= max ? text : null;
}
function safeSourceUrl(value) {
  const raw = cleanString(value, 2000);
  if (!raw) return null;
  try {
    const url = new URL(raw);
    if (!["http:", "https:"].includes(url.protocol) || !url.hostname || url.username || url.password) return null;
    return url.toString();
  } catch { return null; }
}
function validDate(value) {
  if (value === null || value === undefined || value === "") return null;
  if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const date = new Date(value + "T00:00:00.000Z");
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === value ? value : false;
}

export default async function handler(req, res) {
  const origin = req.headers?.origin;
  if (process.env.CLIENT_ORIGIN && origin === process.env.CLIENT_ORIGIN) res.setHeader("Access-Control-Allow-Origin", process.env.CLIENT_ORIGIN);
  res.setHeader("Vary", "Origin");
  res.setHeader("Cache-Control", "no-store, private");
  res.setHeader("Pragma", "no-cache");
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (!["GET", "POST"].includes(req.method)) {
    res.setHeader("Allow", "GET, POST, OPTIONS");
    return sendJson(res, 405, { ok: false, error: "Method not allowed" });
  }
  if (!authenticateKnowledgeReview(req.headers?.authorization, process.env.VEER_KNOWLEDGE_REVIEW_TOKEN)) {
    return sendJson(res, 401, { ok: false, error: "Knowledge review access token is missing or invalid." });
  }

  const owner = process.env.VEER_CLOUD_OWNER_ID || "primary";
  try {
    const sql = getDatabase();
    if (req.method === "GET") {
      const rawId = req.query?.id, rawLimit = req.query?.limit ?? 50;
      if (typeof rawId !== "string" || (typeof rawLimit !== "string" && typeof rawLimit !== "number")) {
        return sendJson(res, 400, { ok: false, error: "A single knowledge item ID and numeric limit are required." });
      }
      const id = parseKnowledgeId(rawId), limit = parseKnowledgeLimit(rawLimit);
      if (!id || !limit) return sendJson(res, 400, { ok: false, error: "A valid item ID and limit from 1 to 100 are required." });
      const rows = await sql`SELECT evidence_id::text, knowledge_id::text, source_url, publisher, published_on, accessed_at, evidence_notes, reviewer_decision, decision_note, actor, created_at FROM veer_knowledge_evidence WHERE owner_id=${owner} AND knowledge_id=${id}::bigint ORDER BY created_at DESC LIMIT ${limit}`;
      return sendJson(res, 200, { ok: true, evidence: rows });
    }

    const body = parseBody(req.body);
    const id = parseKnowledgeId(String(body?.id ?? ""));
    const sourceUrl = safeSourceUrl(body?.sourceUrl);
    const publisher = cleanString(body?.publisher, 240);
    const evidenceNotes = cleanString(body?.evidenceNotes, 4000, 8);
    const publishedOn = validDate(body?.publishedOn);
    const decision = body?.reviewerDecision ?? "pending";
    const decisionNote = body?.decisionNote === undefined || body?.decisionNote === "" ? null : cleanString(body?.decisionNote, 2000);
    if (!id || !sourceUrl || !publisher || !evidenceNotes || publishedOn === false ||
        !["pending", "supports", "does_not_support", "unclear"].includes(decision) ||
        (body?.decisionNote && !decisionNote)) {
      return sendJson(res, 400, { ok: false, error: "Provide a valid item ID, HTTP(S) source URL, publisher, evidence notes, optional YYYY-MM-DD publication date, and an allowed review decision." });
    }
    const item = await sql`SELECT id FROM veer_knowledge WHERE id=${id}::bigint AND owner_id=${owner} LIMIT 1`;
    if (!item.length) return sendJson(res, 404, { ok: false, error: "Knowledge item not found." });
    const rows = await sql`INSERT INTO veer_knowledge_evidence(owner_id, knowledge_id, source_url, publisher, published_on, evidence_notes, reviewer_decision, decision_note) VALUES (${owner}, ${id}::bigint, ${sourceUrl}, ${publisher}, ${publishedOn}, ${evidenceNotes}, ${decision}, ${decisionNote}) RETURNING evidence_id::text, knowledge_id::text, source_url, publisher, published_on, accessed_at, evidence_notes, reviewer_decision, decision_note, actor, created_at`;
    return sendJson(res, 201, { ok: true, evidence: rows[0], note: "Evidence saved as a separate review record. This does not verify or change the knowledge item." });
  } catch {
    return sendJson(res, 500, { ok: false, error: "Source evidence service is unavailable. Apply migration 016 and check database configuration." });
  }
}
