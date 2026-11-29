import { authenticate, CloudTaskError, sendJson, setCors } from "../../lib/cloudTaskStore.js";
import { KnowledgeStoreError, updateKnowledgeReview } from "../../lib/knowledgeStore.js";

const MAX_BODY_BYTES = 2 * 1024;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

function parseBody(req) {
  let body = req.body;
  if (typeof body === "string") {
    if (Buffer.byteLength(body, "utf8") > MAX_BODY_BYTES) throw new KnowledgeStoreError("Request body is too large", 413);
    try { body = JSON.parse(body); } catch { throw new KnowledgeStoreError("Request body must be valid JSON"); }
  }
  if (!body || typeof body !== "object" || Array.isArray(body) ||
      Object.keys(body).some(key => !["knowledge_id", "review_status"].includes(key)) ||
      Buffer.byteLength(JSON.stringify(body), "utf8") > MAX_BODY_BYTES ||
      typeof body.knowledge_id !== "string" || !UUID.test(body.knowledge_id) ||
      !["verified", "needs_review"].includes(body.review_status)) {
    throw new KnowledgeStoreError("Provide a valid knowledge_id and review_status");
  }
  return { knowledgeId: body.knowledge_id, reviewStatus: body.review_status };
}

export function createKnowledgeReviewHandler({ authenticateRequest = authenticate, updateReviewRecord = updateKnowledgeReview } = {}) {
  return async function handler(req, res) {
    setCors(req, res);
    res.setHeader("Access-Control-Allow-Methods", "POST, OPTIONS");
    res.setHeader("Cache-Control", "no-store");
    if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
    if (req.method !== "POST") {
      res.setHeader("Allow", "POST, OPTIONS");
      return sendJson(res, 405, { ok: false, error: "Method not allowed" });
    }
    try {
      const owner = authenticateRequest(req);
      const { knowledgeId, reviewStatus } = parseBody(req);
      const record = await updateReviewRecord(owner, knowledgeId, reviewStatus);
      if (!record) return sendJson(res, 404, { ok: false, error: "Knowledge item not found" });
      return sendJson(res, 200, { ok: true, knowledge: record });
    } catch (error) {
      const status = error instanceof CloudTaskError || error instanceof KnowledgeStoreError ? error.status : 500;
      return sendJson(res, status, {
        ok: false,
        error: status === 500 ? "Knowledge review is temporarily unavailable" : error.message,
      });
    }
  };
}

const handler = createKnowledgeReviewHandler();
export default handler;
