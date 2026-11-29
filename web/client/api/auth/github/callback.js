import { handleOAuthCallback } from "../../../../lib/oauthRouteHandlers.js";

export default function handler(req, res) {
  return handleOAuthCallback(req, res, "github");
}
