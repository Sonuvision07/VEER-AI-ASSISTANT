import { getDatabase, sendJson } from "../../lib/cloudTaskStore.js";
import { getUserSession, parseCookies, verifySessionCsrf, revokeUserSession, clearSessionCookies } from "../../lib/secureSessionStore.js";

export default async function handler(req,res){
  res.setHeader("Cache-Control","no-store");
  if(req.method!=="POST"){res.setHeader("Allow","POST");return sendJson(res,405,{ok:false,error:"Method not allowed"});}
  try{
    const sql=getDatabase(),cookies=parseCookies(req.headers?.cookie||""),sessionToken=cookies["__Host-veer_session"];
    const session=await getUserSession({sql,sessionToken});
    if(!session)return sendJson(res,200,{ok:true,signedOut:true});
    const valid=await verifySessionCsrf({sql,sessionToken,csrfCookie:cookies["__Host-veer_csrf"],csrfHeader:req.headers?.["x-veer-csrf"],origin:req.headers?.origin,expectedOrigin:process.env.VEER_PUBLIC_URL});
    if(!valid)return sendJson(res,403,{ok:false,error:"Request origin or CSRF token is invalid."});
    await revokeUserSession({sql,sessionToken});
    res.setHeader("Set-Cookie",clearSessionCookies());
    return sendJson(res,200,{ok:true,signedOut:true});
  }catch{return sendJson(res,503,{ok:false,error:"Could not sign out right now."});}
}
