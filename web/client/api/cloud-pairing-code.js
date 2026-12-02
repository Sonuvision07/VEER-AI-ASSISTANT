import { authenticate, getDatabase, parsePayload, sendJson, setCors } from "../lib/cloudTaskStore.js";
import { ensureDevicePairingSchema, issueDevicePairingCode } from "../lib/cloudDevicePairing.js";
export default async function handler(req, res) {
  setCors(req, res); res.setHeader("Access-Control-Allow-Methods", "POST, OPTIONS"); res.setHeader("Cache-Control", "no-store");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (req.method !== "POST") { res.setHeader("Allow", "POST, OPTIONS"); return sendJson(res, 405, { ok: false, error: "Method not allowed" }); }
  try {
    const owner = authenticate(req);
    // Consume and validate the request body even though no fields are currently needed.
    const body = parsePayload(req);
    if (Object.keys(body).length) return sendJson(res, 400, { ok: false, error: "This endpoint does not accept request fields" });
    const sql = getDatabase(); await ensureDevicePairingSchema(sql);
    const pairing = await issueDevicePairingCode(sql, owner);
    return sendJson(res, 201, { ok: true, ...pairing });
  } catch (error) {
    const status = Number.isInteger(error?.status) ? error.status : 503;
    return sendJson(res, status, { ok: false, error: status >= 500 ? "Pairing service is temporarily unavailable" : error.message });
  }
}