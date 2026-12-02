import { authenticate, authenticateCloudRequest, ensureCloudSchema, getDatabase, parsePayload, sendJson, setCors } from "../../lib/cloudTaskStore.js";
import { listCloudTaskHistory, parseTaskHistoryQuery } from "../../lib/cloudTaskHistory.js";
import { getCloudTaskStatus } from "../../lib/cloudTaskStatus.js";
import { ensureDevicePairingSchema, issueDevicePairingCode, redeemDevicePairingCode, revokeCloudDevice } from "../../lib/cloudDevicePairing.js";

export default async function handler(req, res) {
  setCors(req, res);
  res.setHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
  res.setHeader("Cache-Control", "no-store");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  const route = req.query?.route;
  try {
    const sql = getDatabase();
    if (route === "pair") {
      if (req.method !== "POST") return sendJson(res, 405, { ok: false, error: "Method not allowed" });
      await ensureDevicePairingSchema(sql);
      const body = parsePayload(req);
      const device = await redeemDevicePairingCode(sql, body.code, body.device_name);
      return sendJson(res, 201, { ok: true, device });
    }
    if (route === "pairing-code" || route === "revoke") {
      if (req.method !== "POST") return sendJson(res, 405, { ok: false, error: "Method not allowed" });
      const owner = authenticate(req);
      await ensureDevicePairingSchema(sql);
      if (route === "pairing-code") {
        const body = parsePayload(req);
        if (Object.keys(body).length) return sendJson(res, 400, { ok: false, error: "This endpoint does not accept request fields" });
        return sendJson(res, 201, { ok: true, ...(await issueDevicePairingCode(sql, owner)) });
      }
      const revoked = await revokeCloudDevice(sql, owner, parsePayload(req).device_id);
      if (!revoked) return sendJson(res, 404, { ok: false, error: "Device not found or already revoked" });
      return sendJson(res, 200, { ok: true, revoked: true });
    }
    if (route === "status" || route === "history") {
      if (req.method !== "GET") return sendJson(res, 405, { ok: false, error: "Method not allowed" });
      const owner = await authenticateCloudRequest(req, sql);
      await ensureCloudSchema(sql);
      if (route === "status") {
        const task = await getCloudTaskStatus(sql, owner, req.query?.taskId);
        if (!task) return sendJson(res, 404, { ok: false, error: "Task not found" });
        return sendJson(res, 200, { ok: true, task });
      }
      const options = parseTaskHistoryQuery(req.query || {});
      const tasks = await listCloudTaskHistory(sql, owner, options);
      return sendJson(res, 200, { ok: true, tasks, pagination: { limit: options.limit, offset: options.offset, count: tasks.length } });
    }
    return sendJson(res, 404, { ok: false, error: "Unknown cloud route" });
  } catch (error) {
    const status = Number.isInteger(error?.status) ? error.status : 503;
    return sendJson(res, status, { ok: false, error: status >= 500 ? "Cloud service is temporarily unavailable" : error.message });
  }
}