import { authenticate, CloudTaskError, sendJson, setCors } from "../../lib/cloudTaskStore.js";
import { ResearchSearchError, searchWeb } from "../../lib/researchSearch.js";
import { fetchResearchSource } from "../../lib/researchSources.js";
import { synthesizeResearch } from "../../lib/researchSynthesis.js";
import { KnowledgeStoreError, saveKnowledge } from "../../lib/knowledgeStore.js";

const MAX_BODY_BYTES = 2 * 1024;
const MAX_TOPIC = 240;

function parseBody(req) {
  let body = req.body;
  if (typeof body === "string") {
    if (Buffer.byteLength(body, "utf8") > MAX_BODY_BYTES) throw new KnowledgeStoreError("Request body is too large", 413);
    try { body = JSON.parse(body); } catch { throw new KnowledgeStoreError("Request body must be valid JSON"); }
  }
  if (!body || typeof body !== "object" || Array.isArray(body) ||
      Object.keys(body).some(k => !["topic", "review_days"].includes(k)) ||
      Buffer.byteLength(JSON.stringify(body), "utf8") > MAX_BODY_BYTES ||
      typeof body.topic !== "string" || !body.topic.trim() || body.topic.trim().length > MAX_TOPIC) {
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
    const search = await searchWeb({ query: topic, max_results: 5 });
    const fetched = await Promise.all(search.results.map(async result => {
      try {
        const page = await fetchResearchSource(result.url);
        return {
          title: page.title || result.title,
          url: page.url,
          snippet: page.content.slice(0, 1_800),
          publishedAt: result.publishedAt,
          retrievedAt: page.fetchedAt,
        };
      } catch {
        return { ...result, snippet: result.snippet.slice(0, 1_800) };
      }
    }));
    const sources = fetched.filter(source => source.snippet?.trim()).slice(0, 5);
    if (!sources.length) throw new ResearchSearchError("No readable sources were found; nothing was saved", 422);
    const research = await synthesizeResearch({ query: topic, sources });
    if (!research.citations.length) {
      throw new ResearchSearchError("The research answer had no valid source citations; nothing was saved", 422);
    }
    const saved = await saveKnowledge(owner, {
      topic,
      summary: research.answer,
      sources: research.sources,
      confidence: 0.5,
      review_days: reviewDays,
    });
    return sendJson(res, 200, {
      ok: true,
      saved: Boolean(saved),
      knowledge: saved,
      provider: search.provider,
      citation_count: research.citations.length,
      note: "Saved as source-grounded reference knowledge; it is not model retraining.",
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
