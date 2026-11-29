import { createCipheriv, createDecipheriv, randomBytes } from "node:crypto";
import { authenticate, getDatabase, sendJson, setCors, CloudTaskError } from "../../lib/cloudTaskStore.js";

const PROVIDERS = new Set(["gemini","groq","openrouter","openai","xai"]);
function vaultKey() {
  const raw = process.env.VEER_CREDENTIAL_ENCRYPTION_KEY || "";
  if (!/^[a-fA-F0-9]{64}$/.test(raw)) throw new CloudTaskError("Credential vault encryption key must be 32 bytes encoded as 64 hex characters",503);
  return Buffer.from(raw,"hex");
}
function encrypt(value) {
  const iv=randomBytes(12), cipher=createCipheriv("aes-256-gcm",vaultKey(),iv);
  const encrypted=Buffer.concat([cipher.update(value,"utf8"),cipher.final()]);
  return {iv:iv.toString("hex"),tag:cipher.getAuthTag().toString("hex"),data:encrypted.toString("hex")};
}
function decrypt(row) {
  const decipher=createDecipheriv("aes-256-gcm",vaultKey(),Buffer.from(row.iv,"hex"));
  decipher.setAuthTag(Buffer.from(row.tag,"hex"));
  return Buffer.concat([decipher.update(Buffer.from(row.data,"hex")),decipher.final()]).toString("utf8");
}
async function schema(sql) {
  await sql`CREATE TABLE IF NOT EXISTS veer_provider_credentials (
    owner TEXT NOT NULL, provider TEXT NOT NULL, encrypted_data TEXT NOT NULL,
    iv TEXT NOT NULL, auth_tag TEXT NOT NULL, updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY(owner,provider)
  )`;
}
export default async function handler(req,res) {
  setCors(req,res); res.setHeader("Access-Control-Allow-Methods","GET,POST,DELETE,OPTIONS");
  res.setHeader("Cache-Control","no-store");
  if(req.method==="OPTIONS"){res.statusCode=204;return res.end();}
  try {
    const owner=authenticate(req),sql=getDatabase(); await schema(sql);
    if(req.method==="GET") {
      const rows=await sql`SELECT provider,updated_at FROM veer_provider_credentials WHERE owner=${owner} ORDER BY provider`;
      return sendJson(res,200,{ok:true,credentials:rows.map(r=>({provider:r.provider,updatedAt:new Date(r.updated_at).toISOString()}))});
    }
    if(req.method==="POST" || req.method==="DELETE") {
      let body=req.body;if(typeof body==="string"){try{body=JSON.parse(body)}catch{return sendJson(res,400,{error:"Invalid JSON"})}}
      if(!body||typeof body!=="object"||!PROVIDERS.has(body.provider))return sendJson(res,400,{error:"Invalid provider"});
      if(req.method==="DELETE") {
        await sql`DELETE FROM veer_provider_credentials WHERE owner=${owner} AND provider=${body.provider}`;
        return sendJson(res,200,{ok:true,deleted:true});
      }
      if(typeof body.apiKey!=="string"||body.apiKey.trim().length<8||body.apiKey.length>4096)return sendJson(res,400,{error:"API key length is invalid"});
      const enc=encrypt(body.apiKey.trim());
      await sql`INSERT INTO veer_provider_credentials(owner,provider,encrypted_data,iv,auth_tag,updated_at)
        VALUES(${owner},${body.provider},${enc.data},${enc.iv},${enc.tag},NOW())
        ON CONFLICT(owner,provider) DO UPDATE SET encrypted_data=EXCLUDED.encrypted_data,iv=EXCLUDED.iv,auth_tag=EXCLUDED.auth_tag,updated_at=NOW()`;
      return sendJson(res,200,{ok:true,saved:true,provider:body.provider});
    }
    res.setHeader("Allow","GET,POST,DELETE,OPTIONS");return sendJson(res,405,{error:"Method not allowed"});
  }catch(e){const status=Number.isInteger(e?.status)?e.status:500;return sendJson(res,status,{error:status===500?"Credential vault request failed":e.message});}
}
