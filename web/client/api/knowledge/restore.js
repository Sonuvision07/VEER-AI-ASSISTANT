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
    const snapshots=await sql`SELECT old_record FROM veer_knowledge_audit WHERE audit_id=${auditId}::bigint AND knowledge_id=${id}::bigint AND owner_id=${owner} AND action='updated' LIMIT 1`;
    const old=snapshots[0]?.old_record;
    if (!old || typeof old.title!=="string" || typeof old.content!=="string" || old.content.length<12 || old.content.length>12000) return sendJson(res,404,{ok:false,error:"Restorable version not found."});
    const rows=await sql`UPDATE veer_knowledge AS k SET
      title = ${old.title.slice(0,240)},
      content = ${old.content},
      fingerprint = ${fingerprint(old.content)},
      source_type = ${String(old.source_type||"user").slice(0,40)},
      source_ref = ${typeof old.source_ref==="string"?old.source_ref.slice(0,500):null},
      tags = ${Array.isArray(old.tags)?old.tags.filter(tag=>typeof tag==="string").map(tag=>tag.slice(0,40)).slice(0,20):[]},
      status = 'unverified',
      updated_at = NOW()
      WHERE k.id=${id}::bigint AND k.owner_id=${owner}
        AND k.updated_at=${body.expectedUpdatedAt}::timestamptz
      RETURNING k.id::text,k.title,k.content,k.source_type,k.source_ref,k.tags,k.status,k.created_at,k.updated_at`;
    if (!rows.length) return sendJson(res,409,{ok:false,conflict:true,error:"This item changed since it was loaded. Reload it before restoring."});
    return sendJson(res,200,{ok:true,item:rows[0],status:"unverified"});
  } catch (error) {
    if (error && typeof error==="object" && error.code==="23505") return sendJson(res,409,{ok:false,conflict:true,error:"That earlier content already exists as another knowledge item. No changes were made."});
    return sendJson(res,500,{ok:false,error:"Knowledge restore failed. Check migration 014 and database availability."});
  }
}