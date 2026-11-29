import { getDatabase, sendJson } from "../lib/cloudTaskStore.js";
import { authenticateKnowledgeReview, parseKnowledgeId, parseKnowledgeLimit, parseKnowledgeStatus } from "../lib/knowledgeReview.js";

export const config = { api: { bodyParser: { sizeLimit: "8kb" } } };
function parseBody(body) {
  if (typeof body === "string") { try { body = JSON.parse(body); } catch { return null; } }
  return body && typeof body === "object" && !Array.isArray(body) ? body : null;
}
export default async function handler(req, res) {
  const origin = req.headers?.origin;
  if (process.env.CLIENT_ORIGIN && origin === process.env.CLIENT_ORIGIN) res.setHeader("Access-Control-Allow-Origin", process.env.CLIENT_ORIGIN);
  res.setHeader("Vary", "Origin");
  res.setHeader("Access-Control-Allow-Methods", "GET, PATCH, DELETE, OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (!["GET", "PATCH", "DELETE"].includes(req.method)) {
    res.setHeader("Allow", "GET, PATCH, DELETE, OPTIONS");
    return sendJson(res, 405, { ok: false, error: "Method not allowed" });
  }
  if (!authenticateKnowledgeReview(req.headers?.authorization, process.env.VEER_KNOWLEDGE_REVIEW_TOKEN)) {
    return sendJson(res, 401, { ok: false, error: "Knowledge review access token is missing or invalid." });
  }
  try {
    const sql = getDatabase(), owner = process.env.VEER_CLOUD_OWNER_ID || "primary";
    if (req.method === "GET") {
      const status = req.query?.status === undefined ? null : parseKnowledgeStatus(req.query.status);
      if (req.query?.status !== undefined && !status) return sendJson(res, 400, { ok: false, error: "Invalid knowledge status." });
      const limit = parseKnowledgeLimit(req.query?.limit);
      if (!limit) return sendJson(res, 400, { ok: false, error: "Limit must be between 1 and 100." });
      const rows = status
        ? await sql`SELECT id::text, title, content, source_type, source_ref, tags, status, created_at, updated_at FROM veer_knowledge WHERE owner_id=${owner} AND status=${status} ORDER BY updated_at DESC LIMIT ${limit}`
        : await sql`SELECT id::text, title, content, source_type, source_ref, tags, status, created_at, updated_at FROM veer_knowledge WHERE owner_id=${owner} ORDER BY updated_at DESC LIMIT ${limit}`;
      return sendJson(res, 200, { ok: true, items: rows });
    }
    const body = parseBody(req.body);
    const id = parseKnowledgeId(String(body?.id ?? req.query?.id ?? ""));
    if (!id) return sendJson(res, 400, { ok: false, error: "A valid knowledge item ID is required." });
    if (req.method === "PATCH") {
      const hasTitle = Object.prototype.hasOwnProperty.call(body || {}, "title");
      const hasContent = Object.prototype.hasOwnProperty.call(body || {}, "content");
      const hasStatus = Object.prototype.hasOwnProperty.call(body || {}, "status");
      const isEdit = hasTitle || hasContent;
      const status = hasStatus ? parseKnowledgeStatus(body?.status) : null;
      if (hasStatus && !status) return sendJson(res, 400, { ok: false, error: "Status must be unverified, verified, or rejected." });
      if (isEdit && hasStatus) return sendJson(res, 400, { ok: false, error: "Edit content and change review status in separate requests. Every content edit resets the item to unverified." });
      if (!isEdit && !hasStatus) return sendJson(res, 400, { ok: false, error: "Provide a status change or edited title/content." });
      const title = hasTitle && typeof body.title === "string" ? body.title.trim() : null;
      const content = hasContent && typeof body.content === "string" ? body.content.trim() : null;
      if ((hasTitle && (!title || title.length > 240)) || (hasContent && (!content || content.length < 12 || content.length > 12000))) {
        return sendJson(res, 400, { ok: false, error: "Title must be 1–240 characters and content 12–12,000 characters." });
      }
      if (isEdit && (typeof body.expectedUpdatedAt !== "string" || !Number.isFinite(Date.parse(body.expectedUpdatedAt)))) {
        return sendJson(res, 400, { ok: false, error: "A valid expectedUpdatedAt value is required for safe editing." });
      }
      const current = await sql`SELECT status, updated_at FROM veer_knowledge WHERE id=${id}::bigint AND owner_id=${owner} LIMIT 1`;
      if (!current.length) return sendJson(res, 404, { ok: false, error: "Knowledge item not found." });
      if (current[0].status === "verified" && (isEdit || (status && status !== "verified")) && body?.confirmVerifiedChange !== true) {
        return sendJson(res, 409, { ok: true, confirmationRequired: true, error: "This item is verified. Explicit confirmation is required before changing trusted knowledge." });
      }
      if (isEdit) {
        const rows = await sql`UPDATE veer_knowledge SET
          title = CASE WHEN ${hasTitle} THEN ${title} ELSE title END,
          content = CASE WHEN ${hasContent} THEN ${content} ELSE content END,
          status = 'unverified',
          updated_at = NOW()
          WHERE id=${id}::bigint AND owner_id=${owner} AND updated_at=${body.expectedUpdatedAt}::timestamptz
          RETURNING id::text, title, content, source_type, source_ref, tags, status, created_at, updated_at`;
        if (!rows.length) return sendJson(res, 409, { ok: false, conflict: true, error: "This knowledge item changed since it was loaded. Reload it before saving." });
        return sendJson(res, 200, { ok: true, item: rows[0] });
      }
      const rows = await sql`UPDATE veer_knowledge SET status=${status}, updated_at=NOW() WHERE id=${id}::bigint AND owner_id=${owner} RETURNING id::text, title, status, updated_at`;
      if (!rows.length) return sendJson(res, 404, { ok: false, error: "Knowledge item not found." });
      return sendJson(res, 200, { ok: true, item: rows[0] });
    }
    const current = await sql`SELECT status FROM veer_knowledge WHERE id=${id}::bigint AND owner_id=${owner} LIMIT 1`;
    if (!current.length) return sendJson(res, 404, { ok: false, error: "Knowledge item not found." });
    if (current[0].status === "verified" && body?.confirmVerifiedChange !== true) {
      return sendJson(res, 409, { ok: false, confirmationRequired: true, error: "This item is verified. Explicit confirmation is required before deletion." });
    }
    const rows = await sql`DELETE FROM veer_knowledge WHERE id=${id}::bigint AND owner_id=${owner} RETURNING id::text`;
    if (!rows.length) return sendJson(res, 404, { ok: false, error: "Knowledge item not found." });
    return sendJson(res, 200, { ok: true, deleted: id });
  } catch {
    return sendJson(res, 500, { ok: false, error: "Knowledge review service is temporarily unavailable." });
  }
}
