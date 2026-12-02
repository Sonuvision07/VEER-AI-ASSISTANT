import { authenticate, getDatabase, parsePayload, sendJson, setCors } from "../lib/cloudTaskStore.js";
import { ensureDevicePairingSchema, revokeCloudDevice } from "../lib/cloudDevicePairing.js";
export default async function handler(req, res) {
  setCors(req, res); res.setHeader("Access-Control-Allow-Methods", "POST, OPTIONS"); res.setHeader("Cache-Control", "no-store");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (req.method !== "POST") { res.setHeader("Allow", "POST, OPTIONS"); return sendJson(res, 405, { ok: false, error: "Method not allowed" }); }
  try {
    const owner = authenticate(req), body = parsePayload(req);
    const sql = getDatabase(); await ensureDevicePairingSchema(sql);
    const revoked = await revokeCloudDevice(sql, owner, body.device_id);
    if (!revoked) return sendJson(res, 404, { ok: false, error: "Device not found or already revoked" });
    return sendJson(res, 200, { ok: true, revoked: true });
  } catch (error) {
    const status = Number.isInteger(error?.status) ? error.status : 503;
    return sendJson(res, status, { ok: false, error: status >= 500 ? "Device service is temporarily unavailable" : error.message });
  }
}