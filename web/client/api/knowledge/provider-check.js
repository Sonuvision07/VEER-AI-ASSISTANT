import { authenticate, CloudTaskError, sendJson, setCors } from "../../lib/cloudTaskStore.js";
import { ResearchSearchError } from "../../lib/researchSearch.js";
import { checkResearchProvider } from "../../lib/researchSynthesis.js";

export default async function handler(req, res) {
  setCors(req, res);
  res.setHeader("Access-Control-Allow-Methods", "POST, OPTIONS");
  res.setHeader("Cache-Control", "no-store");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST, OPTIONS");
    return sendJson(res, 405, { ok: false, error: "Method not allowed" });
  }
  try {
    authenticate(req);
    const result = await checkResearchProvider();
    return sendJson(res, 200, result);
  } catch (error) {
    const status = error instanceof CloudTaskError || error instanceof ResearchSearchError ? error.status : 500;
    return sendJson(res, status, {
      ok: false,
      error: status === 401 ? error.message :
        status === 503 ? error.message :
        "No configured AI provider passed the connectivity check",
    });
  }
}
