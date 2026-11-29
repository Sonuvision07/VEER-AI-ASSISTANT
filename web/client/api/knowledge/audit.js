import { getDatabase, sendJson } from "../lib/cloudTaskStore.js";
import { authenticateKnowledgeReview, parseKnowledgeId, parseKnowledgeLimit } from "../lib/knowledgeReview.js";
export default async function handler(req, res) {
  if (process.env.CLIENT_ORIGIN && req.headers?.origin === process.env.CLIENT_ORIGIN) res.setHeader("Access-Control-Allow-Origin", process.env.CLIENT_ORIGIN);
  res.setHeader("Vary", "Origin");
  res.setHeader("Cache-Control", "no-store, private");
  res.setHeader("Pragma", "no-cache");
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("Access-Control-Allow-Methods", "GET, OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (req.method !== "GET") { res.setHeader("Allow", "GET, OPTIONS"); return sendJson(res, 405, { ok:false,error:"Method not allowed" }); }
  if (!authenticateKnowledgeReview(req.headers?.authorization, process.env.VEER_KNOWLEDGE_REVIEW_TOKEN)) return sendJson(res,401,{ok:false,error:"Knowledge review access token is missing or invalid."});
  const rawId=req.query?.id, rawLimit=req.query?.limit ?? 20;
  if ((rawId !== undefined && typeof rawId !== "string") || (typeof rawLimit !== "string" && typeof rawLimit !== "number")) return sendJson(res,400,{ok:false,error:"A single item ID and a numeric limit are required."});
  const id=parseKnowledgeId(String(rawId ?? "")),limit=parseKnowledgeLimit(rawLimit);
  if(!id||!limit)return sendJson(res,400,{ok:false,error:"A valid item ID and limit from 1 to 100 are required."});
  try {
    const sql=getDatabase(),owner=process.env.VEER_CLOUD_OWNER_ID||"primary";
    const rows=await sql`SELECT audit_id::text, knowledge_id::text, action, old_record, new_record, actor, created_at FROM veer_knowledge_audit WHERE owner_id=${owner} AND knowledge_id=${id}::bigint ORDER BY created_at DESC LIMIT ${limit}`;
    return sendJson(res,200,{ok:true,history:rows});
  } catch { return sendJson(res,500,{ok:false,error:"Knowledge audit history is unavailable. Apply migration 014 first."}); }
}
