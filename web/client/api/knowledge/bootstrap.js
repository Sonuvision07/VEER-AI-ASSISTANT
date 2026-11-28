import { authenticate, CloudTaskError, sendJson, setCors } from "../../lib/cloudTaskStore.js";
import { ResearchSearchError } from "../../lib/researchSearch.js";
import { KnowledgeStoreError } from "../../lib/knowledgeStore.js";
import { learnTopic } from "../../lib/knowledgeLearning.js";
import { getBootstrapBatch, KNOWLEDGE_PACK_NAMES } from "../../lib/knowledgeBootstrapCatalog.js";

const MAX_BODY_BYTES = 1024;

function parseBody(req) {
  let body = req.body;
  if (typeof body === "string") {
    if (Buffer.byteLength(body, "utf8") > MAX_BODY_BYTES) throw new KnowledgeStoreError("Request body is too large", 413);
    try { body = JSON.parse(body); } catch { throw new KnowledgeStoreError("Request body must be valid JSON"); }
  }
  if (!body || typeof body !== "object" || Array.isArray(body) ||
      Object.keys(body).some(key => !["pack", "start_index", "batch_size"].includes(key)) ||
      Buffer.byteLength(JSON.stringify(body), "utf8") > MAX_BODY_BYTES ||
      typeof body.pack !== "string" || !KNOWLEDGE_PACK_NAMES.includes(body.pack)) {
    throw new KnowledgeStoreError("Choose a valid knowledge pack");
  }
  const startIndex = body.start_index === undefined ? 0 : body.start_index;
  const batchSize = body.batch_size === undefined ? 1 : body.batch_size;
  try {
    return getBootstrapBatch(body.pack, startIndex, batchSize);
  } catch (error) {
    throw new KnowledgeStoreError(error.message);
  }
}

export const config = { maxDuration: 60 };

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
    const batch = parseBody(req);
    const results = [];
    // Sequential processing bounds provider spend and avoids flooding the free quotas.
    for (const topic of batch.topics) {
      try {
        const result = await learnTopic(owner, topic, 30);
        results.push({ topic, ok: true, saved: result.saved, citations: result.citation_count, provider: result.provider });
      } catch (error) {
        results.push({
          topic,
          ok: false,
          error: error?.status === 429 ? "Provider quota reached; retry this topic later" :
            error?.status === 503 ? "A required provider is not configured" : "Topic research failed",
        });
      }
    }
    const succeeded = results.filter(item => item.ok).length;
    return sendJson(res, 200, {
      ok: true,
      pack: batch.pack,
      total_topics: batch.total,
      start_index: batch.start_index,
      next_index: batch.next_index,
      done: batch.done,
      processed: results.length,
      succeeded,
      failed: results.length - succeeded,
      results,
      note: "This imports source-cited reference notes; it does not copy or retrain any provider's model.",
    });
  } catch (error) {
    const status = error instanceof CloudTaskError || error instanceof ResearchSearchError || error instanceof KnowledgeStoreError
      ? error.status : 500;
    return sendJson(res, status, {
      ok: false,
      error: status === 500 ? "Knowledge bootstrap is temporarily unavailable" : error.message,
    });
  }
}
