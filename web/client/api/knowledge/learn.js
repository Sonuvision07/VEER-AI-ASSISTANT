import { authenticate, CloudTaskError, sendJson, setCors } from "../../lib/cloudTaskStore.js";
import { ResearchSearchError } from "../../lib/researchSearch.js";
import { KnowledgeStoreError } from "../../lib/knowledgeStore.js";
import { learnTopic } from "../../lib/knowledgeLearning.js";

const MAX_BODY_BYTES = 2 * 1024;

function parseBody(req) {
  let body = req.body;
  if (typeof body === "string") {
    if (Buffer.byteLength(body, "utf8") > MAX_BODY_BYTES) throw new KnowledgeStoreError("Request body is too large", 413);
    try { body = JSON.parse(body); } catch { throw new KnowledgeStoreError("Request body must be valid JSON"); }
  }
  if (!body || typeof body !== "object" || Array.isArray(body) ||
      Object.keys(body).some(k => !["topic", "review_days"].includes(k)) ||
      Buffer.byteLength(JSON.stringify(body), "utf8") > MAX_BODY_BYTES ||
      typeof body.topic !== "string" || !body.topic.trim()) {
    throw new KnowledgeStoreError("Provide a valid learning topic");
  }
  const reviewDays = body.review_days === undefined ? 30 : body.review_days;
  if (!Number.isInteger(reviewDays) || reviewDays < 1 || reviewDays > 365) {
    throw new KnowledgeStoreError("review_days must be from 1 to 365");
  }
  return { topic: body.topic.trim(), reviewDays };
}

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
    const { topic, reviewDays } = parseBody(req);
    const result = await learnTopic(owner, topic, reviewDays);
    return sendJson(res, 200, {
      ok: true,
      ...result,
      note: "Saved as source-grounded reference knowledge; this does not retrain the foundation model.",
    });
  } catch (error) {
    const status = error instanceof CloudTaskError || error instanceof ResearchSearchError || error instanceof KnowledgeStoreError
      ? error.status : 500;
    return sendJson(res, status, {
      ok: false,
      error: status === 500 ? "Knowledge learning is temporarily unavailable" : error.message,
    });
  }
}
