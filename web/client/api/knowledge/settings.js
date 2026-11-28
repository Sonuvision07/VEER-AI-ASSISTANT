import { authenticate, CloudTaskError, sendJson, setCors } from "../../lib/cloudTaskStore.js";
import { KnowledgeStoreError } from "../../lib/knowledgeStore.js";
import { getKnowledgeSettings, updateKnowledgeSettings } from "../../lib/knowledgeSettings.js";

export default async function handler(req,res) {
  setCors(req,res); res.setHeader("Access-Control-Allow-Methods","POST, OPTIONS"); res.setHeader("Cache-Control","no-store");
  if(req.method==="OPTIONS"){res.statusCode=204;return res.end();}
  if(req.method!=="POST"){res.setHeader("Allow","POST, OPTIONS");return sendJson(res,405,{ok:false,error:"Method not allowed"});}
  try {
    const owner=authenticate(req); let body=req.body;
    if(typeof body==="string"){if(Buffer.byteLength(body,"utf8")>1024) throw new KnowledgeStoreError("Request too large",413); try{body=JSON.parse(body);}catch{throw new KnowledgeStoreError("Invalid JSON");}}
    if(!body||typeof body!=="object"||Array.isArray(body)||!["get","update"].includes(body.action)||
      Buffer.byteLength(JSON.stringify(body),"utf8")>1024) throw new KnowledgeStoreError("Action must be get or update");
    const allowedKeys=body.action==="get"?["action"]:["action","daily_enabled","daily_topic"];
    if(Object.keys(body).some(key=>!allowedKeys.includes(key))) throw new KnowledgeStoreError("Settings request contains unsupported fields");
    const result=body.action==="get" ? await getKnowledgeSettings(owner) : await updateKnowledgeSettings(owner,{daily_enabled:body.daily_enabled,daily_topic:body.daily_topic});
    return sendJson(res,200,{ok:true,settings:result});
  } catch(error) {
    const status=error instanceof CloudTaskError||error instanceof KnowledgeStoreError?error.status:500;
    return sendJson(res,status,{ok:false,error:status===500?"Knowledge settings unavailable":error.message});
  }
}
