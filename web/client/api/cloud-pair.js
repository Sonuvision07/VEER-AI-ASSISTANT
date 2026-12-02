import { getDatabase, parsePayload, sendJson, setCors } from "../lib/cloudTaskStore.js";
import { ensureDevicePairingSchema, redeemDevicePairingCode } from "../lib/cloudDevicePairing.js";
export default async function handler(req, res) {
  setCors(req, res); res.setHeader("Access-Control-Allow-Methods", "POST, OPTIONS"); res.setHeader("Cache-Control", "no-store");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (req.method !== "POST") { res.setHeader("Allow", "POST, OPTIONS"); return sendJson(res, 405, { ok: false, error: "Method not allowed" }); }
  try {
    const body = parsePayload(req);
    const sql = getDatabase(); await ensureDevicePairingSchema(sql);
    const device = await redeemDevicePairingCode(sql, body.code, body.device_name);
    // The raw device token is returned once; only its SHA-256 hash is persisted.
    return sendJson(res, 201, { ok: true, device });
  } catch (error) {
    const status = Number.isInteger(error?.status) ? error.status : 503;
    return sendJson(res, status, { ok: false, error: status >= 500 ? "Pairing service is temporarily unavailable" : error.message });
  }
}