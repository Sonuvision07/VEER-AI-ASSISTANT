import { createHash } from "node:crypto";
import { getDatabase, sendJson } from "../lib/cloudTaskStore.js";
import { authenticateKnowledgeReview, parseKnowledgeId } from "../lib/knowledgeReview.js";

function fingerprint(value) {
  const normalized = String(value).normalize("NFKC").toLocaleLowerCase("en").replace(/\\s+/g, " ").trim();
  return createHash("sha256").update(normalized).digest("hex");
}
function parseBody(body) {
  if (typeof body === "string") { try { body = JSON.parse(body); } catch { return null; } }
  return body && typeof body === "object" && !Array.isArray(body) ? body : null;
}
export default async function handler(req, res) {
  if (process.env.CLIENT_ORIGIN && req.headers?.origin === process.env.CLIENT_ORIGIN) res.setHeader("Access-Control-Allow-Origin", process.env.CLIENT_ORIGIN);
  res.setHeader("Vary", "Origin");
  res.setHeader("Access-Control-Allow-Methods", "POST, OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (req.method !== "POST") { res.setHeader("Allow", "POST, OPTIONS"); return sendJson(res,405,{ok:false,error:"Method not allowed"}); }
  if (!authenticateKnowledgeReview(req.headers?.authorization,process.env.VEER_KNOWLEDGE_REVIEW_TOKEN)) return sendJson(res,401,{ok:false,error:"Knowledge review access token is missing or invalid."});
  const body=parseBody(req.body);
  const id=parseKnowledgeId(String(body?.id??"")), auditId=parseKnowledgeId(String(body?.auditId??""));
  if (!id||!auditId||typeof body?.expectedUpdatedAt!=="string"||!Number.isFinite(Date.parse(body.expectedUpdatedAt))) return sendJson(res,400,{ok:false,error:"Valid item ID, audit ID and expectedUpdatedAt are required."});
  try {
    const sql=getDatabase(),owner=process.env.VEER_CLOUD_OWNER_ID||"primary";
    const rows=await sql`UPDATE veer_knowledge AS k SET
      title = a.old_record->>'title',
      content = a.old_record->>'content',
      fingerprint = ${${fingerprint(String(body?.restoreContent ?? ''))}},
      source_type = COALESCE(a.old_record->>'source_type','user'),
      source_ref = a.old_record->>'source_ref',
      tags = CASE WHEN jsonb_typeof(a.old_record->'tags')='array' THEN ARRAY(SELECT jsonb_array_elements_text(a.old_record->'tags')) ELSE '{}'::text[] END,
      status = 'unverified',
      updated_at = NOW()
      FROM veer_knowledge_audit AS a
      WHERE k.id=${id}::bigint AND k.owner_id=${owner}
        AND k.updated_at=${body.expectedUpdatedAt}::timestamptz
        AND a.audit_id=${auditId}::bigint AND a.knowledge_id=k.id AND a.owner_id=k.owner_id
        AND a.action='updated' AND a.old_record ? 'title' AND a.old_record ? 'content'
      RETURNING k.id::text,k.title,k.content,k.source_type,k.source_ref,k.tags,k.status,k.created_at,k.updated_at`;
    if (!rows.length) return sendJson(res,409,{ok:false,conflict:true,error:"Restore source is unavailable or this item changed. Reload history and try again."});
    return sendJson(res,200,{ok:true,item:rows[0],status:"unverified"});
  } catch (error) {
    if (error && typeof error==="object" && error.code==="23505") return sendJson(res,409,{ok:false,conflict:true,error:"That earlier content already exists as another knowledge item. No changes were made."});
    return sendJson(res,500,{ok:false,error:"Knowledge restore failed. Check migration 014 and database availability."});
  }
}