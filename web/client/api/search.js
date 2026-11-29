import { normalizeWebSearchQuery, normalizeWebSearchResults } from "../lib/liveWebSearch.js";

const corsOrigin = process.env.CLIENT_ORIGIN || "*";
const requestCounts = new Map();

function json(res, status, payload) {
  res.statusCode = status;
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  res.setHeader("Cache-Control", "no-store");
  return res.end(JSON.stringify(payload));
}

function allowedRequest(req) {
  const now = Date.now();
  const forwarded = req.headers["x-forwarded-for"];
  const key = typeof forwarded === "string" ? forwarded.split(",")[0].trim().slice(0, 80) : "unknown";
  const prior = requestCounts.get(key);
  if (!prior || now - prior.start >= 60000) requestCounts.set(key, { start: now, count: 1 });
  else if (prior.count >= 15) return false;
  else prior.count++;
  if (requestCounts.size > 2000) {
    for (const [id, entry] of requestCounts) if (now - entry.start >= 60000) requestCounts.delete(id);
  }
  return true;
}

export const config = { api: { bodyParser: { sizeLimit: "16kb" } }, maxDuration: 20 };

export default async function handler(req, res) {
  res.setHeader("Access-Control-Allow-Origin", corsOrigin);
  res.setHeader("Vary", "Origin");
  res.setHeader("Access-Control-Allow-Methods", "POST, OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST, OPTIONS");
    return json(res, 405, { error: "Method not allowed" });
  }
  if (!allowedRequest(req)) return json(res, 429, { error: "Search rate limit reached. Please wait one minute." });
  const query = normalizeWebSearchQuery(req.body?.query);
  if (query.length < 2) return json(res, 400, { error: "Enter a search query of at least 2 characters." });
  const apiKey = process.env.TAVILY_API_KEY;
  if (!apiKey) return json(res, 503, { error: "Live web search is not configured. Add TAVILY_API_KEY to the server environment." });

  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 15000);
  try {
    const upstream = await fetch("https://api.tavily.com/search", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      signal: controller.signal,
      body: JSON.stringify({ api_key: apiKey, query, topic: "general", search_depth: "basic",
        max_results: 8, include_answer: false, include_raw_content: false })
    });
    if (!upstream.ok) return json(res, upstream.status === 429 ? 429 : 502, {
      error: upstream.status === 429 ? "Search provider quota or rate limit reached." : "Live search provider returned an error."
    });
    const payload = await upstream.json();
    return json(res, 200, { query, results: normalizeWebSearchResults(payload, 8) });
  } catch {
    return json(res, controller.signal.aborted ? 504 : 502, {
      error: controller.signal.aborted ? "Live search timed out." : "Live search is temporarily unavailable."
    });
  } finally { clearTimeout(timeout); }
}
