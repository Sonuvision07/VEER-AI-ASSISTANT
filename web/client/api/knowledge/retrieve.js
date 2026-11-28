import { authenticate, CloudTaskError, sendJson, setCors } from "../../lib/cloudTaskStore.js";
import { KnowledgeStoreError, retrieveKnowledge } from "../../lib/knowledgeStore.js";

const MAX_BODY_BYTES = 2 * 1024;

export default async function handler(req, res) {
  setCors(req, res);
  res.setHeader("Access-Control-Allow-Methods", "POST, OPTIONS");
  res.setHeader("Cache-Control", "no-store");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST, OPTIONS");
    return sendJson(res, 405, { ok: false, error: "Method not allowed" });
  }
  try {
    const owner = authenticate(req);
    let body = req.body;
    if (typeof body === "string") {
      if (Buffer.byteLength(body, "utf8") > MAX_BODY_BYTES) throw new KnowledgeStoreError("Request body is too large", 413);
      try { body = JSON.parse(body); } catch { throw new KnowledgeStoreError("Request body must be valid JSON"); }
    }
    if (!body || typeof body !== "object" || Array.isArray(body) ||
        Object.keys(body).some(k => !["query", "limit"].includes(k)) ||
        Buffer.byteLength(JSON.stringify(body), "utf8") > MAX_BODY_BYTES) {
      throw new KnowledgeStoreError("Invalid knowledge retrieval request");
    }
    const records = await retrieveKnowledge(owner, body.query, { limit: body.limit === undefined ? 5 : body.limit });
    return sendJson(res, 200, {
      ok: true,
      knowledge: records.map(record => ({
        id: record.knowledge_id,
        topic: record.topic,
        summary: record.summary,
        sources: record.sources,
        confidence: record.confidence,
        last_verified_at: record.last_verified_at,
        review_after: record.review_after,
        stale: Boolean(record.stale),
      })),
    });
  } catch (error) {
    const status = error instanceof CloudTaskError || error instanceof KnowledgeStoreError ? error.status : 500;
    return sendJson(res, status, { ok: false, error: status === 500 ? "Knowledge retrieval is temporarily unavailable" : error.message });
  }
}
