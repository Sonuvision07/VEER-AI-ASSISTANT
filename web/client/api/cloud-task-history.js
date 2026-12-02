import { authenticateCloudRequest, ensureCloudSchema, getDatabase, sendJson, setCors } from "../lib/cloudTaskStore.js";
import { listCloudTaskHistory, parseTaskHistoryQuery } from "../lib/cloudTaskHistory.js";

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
    const options = parseTaskHistoryQuery(req.query || {});
    await ensureCloudSchema(sql);
    const tasks = await listCloudTaskHistory(sql, owner, options);
    return sendJson(res, 200, {
      ok: true,
      tasks,
      pagination: { limit: options.limit, offset: options.offset, count: tasks.length },
    });
  } catch (error) {
    const status = Number.isInteger(error?.status) ? error.status : 503;
    return sendJson(res, status, {
      ok: false,
      error: status >= 500 ? "Task history is temporarily unavailable" : error.message,
    });
  }
}
