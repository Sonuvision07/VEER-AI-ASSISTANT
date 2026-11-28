import { authenticate, CloudTaskError, sendJson, setCors } from "../../lib/cloudTaskStore.js";
import { KnowledgeStoreError, deleteKnowledge } from "../../lib/knowledgeStore.js";

const MAX_BODY_BYTES = 1024;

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
      try { body = JSON.parse(body); } catch { throw new KnowledgeStoreError("Invalid JSON request"); }
    }
    if (!body || typeof body !== "object" || Array.isArray(body) ||
        Object.keys(body).some(k => k !== "id") ||
        Buffer.byteLength(JSON.stringify(body), "utf8") > MAX_BODY_BYTES) {
      throw new KnowledgeStoreError("Provide a valid knowledge ID");
    }
    const deleted = await deleteKnowledge(owner, body.id);
    return sendJson(res, 200, { ok: true, deleted });
  } catch (error) {
    const status = error instanceof CloudTaskError || error instanceof KnowledgeStoreError ? error.status : 500;
    return sendJson(res, status, { ok: false, error: status === 500 ? "Knowledge deletion is temporarily unavailable" : error.message });
  }
}
