import { getDatabase, sendJson } from "../../lib/cloudTaskStore.js";
import { getUserSession, parseCookies } from "../../lib/secureSessionStore.js";

export default async function handler(req,res){
  res.setHeader("Cache-Control","no-store");
  if(req.method!=="GET"){res.setHeader("Allow","GET");return sendJson(res,405,{ok:false,error:"Method not allowed"});}
  try{
    const cookies=parseCookies(req.headers?.cookie||"");
    const session=await getUserSession({sql:getDatabase(),sessionToken:cookies["__Host-veer_session"]});
    if(!session)return sendJson(res,200,{ok:true,signedIn:false});
    return sendJson(res,200,{ok:true,signedIn:true,ownerId:session.ownerId,expiresAt:session.expiresAt});
  }catch{return sendJson(res,503,{ok:false,error:"Session status is temporarily unavailable."});}
}
