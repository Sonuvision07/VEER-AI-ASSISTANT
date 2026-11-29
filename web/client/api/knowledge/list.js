import { authenticate, CloudTaskError, sendJson, setCors } from "../../lib/cloudTaskStore.js";
import { KnowledgeStoreError, listKnowledge } from "../../lib/knowledgeStore.js";

export function createKnowledgeListHandler({ authenticateRequest = authenticate, listKnowledgeRecords = listKnowledge } = {}) {
  return async function handler(req,res) {
  setCors(req,res); res.setHeader("Access-Control-Allow-Methods","POST, OPTIONS"); res.setHeader("Cache-Control","no-store");
  if(req.method==="OPTIONS"){res.statusCode=204;return res.end();}
  if(req.method!=="POST"){res.setHeader("Allow","POST, OPTIONS");return sendJson(res,405,{ok:false,error:"Method not allowed"});}
  try {
    const owner=authenticateRequest(req); let body=req.body;
    if(typeof body==="string"){if(Buffer.byteLength(body,"utf8")>512) throw new KnowledgeStoreError("Request too large",413);try{body=JSON.parse(body);}catch{throw new KnowledgeStoreError("Invalid JSON");}}
    if(body && (typeof body!=="object"||Array.isArray(body)||Object.keys(body).length)) throw new KnowledgeStoreError("List request takes no fields");
    const records=await listKnowledgeRecords(owner,{limit:20});
    return sendJson(res,200,{ok:true,knowledge:records.map(record=>({
      id:record.knowledge_id,topic:record.topic,summary:record.summary,sources:record.sources,
      confidence:record.confidence,created_at:record.created_at,last_verified_at:record.last_verified_at,review_status:record.review_status,
      review_after:record.review_after,stale:Boolean(record.stale)
    }))});
  } catch(error) {
    const status=error instanceof CloudTaskError||error instanceof KnowledgeStoreError?error.status:500;
    return sendJson(res,status,{ok:false,error:status===500?"Knowledge library unavailable":error.message});
  }
  };
}

const handler = createKnowledgeListHandler();
export default handler;
