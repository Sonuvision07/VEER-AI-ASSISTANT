import { getDatabase, sendJson } from "../lib/cloudTaskStore.js";
import { authenticateKnowledgeReview } from "../lib/knowledgeReview.js";

export const config = { api: { bodyParser: { sizeLimit: "16kb" } } };
function parseBody(body) {
  if (typeof body === "string") { try { body = JSON.parse(body); } catch { return null; } }
  return body && typeof body === "object" && !Array.isArray(body) ? body : null;
}
function normalize(value) { return String(value || "").normalize("NFKC").toLocaleLowerCase("en").replace(/\s+/g, " ").trim(); }
export default async function handler(req, res) {
  const origin = req.headers?.origin;
  if (process.env.CLIENT_ORIGIN && origin === process.env.CLIENT_ORIGIN) res.setHeader("Access-Control-Allow-Origin", process.env.CLIENT_ORIGIN);
  res.setHeader("Vary", "Origin");
  res.setHeader("Access-Control-Allow-Methods", "POST, OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (req.method !== "POST") { res.setHeader("Allow", "POST, OPTIONS"); return sendJson(res, 405, { ok: false, error: "Method not allowed" }); }
  if (!authenticateKnowledgeReview(req.headers?.authorization, process.env.VEER_KNOWLEDGE_REVIEW_TOKEN)) return sendJson(res, 401, { ok: false, error: "Knowledge review access token is missing or invalid." });
  const input = parseBody(req.body), title = typeof input?.title === "string" ? input.title.trim().slice(0, 240) : "", content = typeof input?.content === "string" ? input.content.trim().slice(0, 12000) : "";
  if (title.length < 2 || content.length < 12) return sendJson(res, 400, { ok: false, error: "A title and at least 12 characters of content are required." });
  try {
    const sql = getDatabase(), owner = process.env.VEER_CLOUD_OWNER_ID || "primary";
    const rows = await sql`SELECT id::text, title, content FROM veer_knowledge WHERE owner_id=${owner} AND status='verified' AND lower(title)=lower(${title}) ORDER BY updated_at DESC LIMIT 20`;
    const candidates = rows.filter(row => normalize(row.content) !== normalize(content)).slice(0, 10).map(row => ({ id: String(row.id), title: String(row.title).slice(0, 240) }));
    return sendJson(res, 200, { ok: true, candidates, reviewRequired: candidates.length > 0, note: "Possible matches only; compare both entries before making a decision." });
  } catch {
    return sendJson(res, 500, { ok: false, error: "Knowledge review service is temporarily unavailable." });
  }
}
