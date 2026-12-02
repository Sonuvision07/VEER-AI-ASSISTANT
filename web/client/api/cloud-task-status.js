import { authenticateCloudRequest, getDatabase, sendJson, setCors, ensureCloudSchema } from "../lib/cloudTaskStore.js";
import { getCloudTaskStatus } from "../lib/cloudTaskStatus.js";

export default async function handler(req, res) {
  setCors(req, res);
  res.setHeader("Access-Control-Allow-Methods", "GET, OPTIONS");
  res.setHeader("Cache-Control", "no-store");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (req.method !== "GET") {
    res.setHeader("Allow", "GET, OPTIONS");
    return sendJson(res, 405, { ok: false, error: "Method not allowed" });
  }
  try {
    const sql = getDatabase();
    const owner = await authenticateCloudRequest(req, sql);
    const taskId = req.query?.taskId;
    await ensureCloudSchema(sql);
    const task = await getCloudTaskStatus(sql, owner, taskId);
    if (!task) return sendJson(res, 404, { ok: false, error: "Task not found" });
    return sendJson(res, 200, { ok: true, task });
  } catch (error) {
    const status = Number.isInteger(error?.status) ? error.status : 500;
    return sendJson(res, status, { ok: false, error: status >= 500 ? "Task status is temporarily unavailable" : error.message });
  }
}
