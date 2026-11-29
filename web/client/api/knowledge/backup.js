import { getDatabase, sendJson } from "../../lib/cloudTaskStore.js";
import { authenticateKnowledgeReview } from "../../lib/knowledgeReview.js";

const MAX_BACKUP_ITEMS = 5000;

export default async function handler(req, res) {
  const origin = req.headers?.origin;
  if (process.env.CLIENT_ORIGIN && origin === process.env.CLIENT_ORIGIN) {
    res.setHeader("Access-Control-Allow-Origin", process.env.CLIENT_ORIGIN);
  }
  res.setHeader("Vary", "Origin");
  res.setHeader("Cache-Control", "no-store, private");
  res.setHeader("Pragma", "no-cache");
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("Access-Control-Allow-Methods", "GET, OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");

  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (req.method !== "GET") {
    res.setHeader("Allow", "GET, OPTIONS");
    return sendJson(res, 405, { ok: false, error: "Method not allowed" });
  }
  if (!authenticateKnowledgeReview(req.headers?.authorization, process.env.VEER_KNOWLEDGE_REVIEW_TOKEN)) {
    return sendJson(res, 401, { ok: false, error: "Knowledge review access token is missing or invalid." });
  }

  try {
    const sql = getDatabase();
    const owner = process.env.VEER_CLOUD_OWNER_ID || "primary";
    const rows = await sql`
      SELECT id::text, title, content, source_type, source_ref, tags, status,
        created_at, updated_at
      FROM veer_knowledge
      WHERE owner_id = ${owner}
      ORDER BY id ASC
      LIMIT ${MAX_BACKUP_ITEMS + 1}
    `;
    if (rows.length > MAX_BACKUP_ITEMS) {
      return sendJson(res, 413, {
        ok: false,
        error: "Backup exceeds the 5,000-item export limit. Export in smaller owner-scoped batches is not yet supported."
      });
    }
    const backup = {
      format: "veer-knowledge-backup",
      version: 1,
      exportedAt: new Date().toISOString(),
      itemCount: rows.length,
      items: rows
    };
    res.setHeader("Content-Disposition", 'attachment; filename="veer-knowledge-backup.json"');
    return sendJson(res, 200, backup);
  } catch {
    return sendJson(res, 500, { ok: false, error: "Knowledge backup is unavailable. Check database configuration and migration 013." });
  }
}
