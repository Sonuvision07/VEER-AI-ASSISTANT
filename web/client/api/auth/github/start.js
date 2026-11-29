import { handleOAuthStart } from "../../../../lib/oauthRouteHandlers.js";

export default function handler(req, res) {
  return handleOAuthStart(req, res, "github");
}
