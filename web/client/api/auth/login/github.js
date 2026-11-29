import { handleLoginStart } from "../../../lib/oauthRouteHandlers.js";
export default function handler(req,res){return handleLoginStart(req,res,"github");}
