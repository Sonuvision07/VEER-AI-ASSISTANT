export class TaskHistoryQueryError extends Error {\n  constructor(message) { super(message); this.status = 400; }\n}\n\nconst STATES = new Set(["pending_approval", "queued", "running", "completed", "failed", "cancelled", "expired"]);
const DEFAULT_LIMIT = 20;
const MAX_LIMIT = 50;
const MAX_OFFSET = 10000;

export function parseTaskHistoryQuery(query = {}) {
  const rawLimit = query.limit === undefined ? DEFAULT_LIMIT : Number(query.limit);
  const rawOffset = query.offset === undefined ? 0 : Number(query.offset);
  if (!Number.isInteger(rawLimit) || rawLimit < 1 || rawLimit > MAX_LIMIT) {
    throw new TaskHistoryQueryError("limit must be an integer between 1 and 50");
  }
  if (!Number.isInteger(rawOffset) || rawOffset < 0 || rawOffset > MAX_OFFSET) {
    throw new TaskHistoryQueryError("offset must be an integer between 0 and 10000");
  }
  const state = query.state === undefined ? null : query.state;
  if (state !== null && (typeof state !== "string" || !STATES.has(state))) {
    throw new TaskHistoryQueryError("Invalid task state filter");
  }
  return { limit: rawLimit, offset: rawOffset, state };
}

export function toTaskHistoryItem(row) {
  return {
    task_id: row.task_id,
    operation: row.operation,
    state: row.state,
    created_at: new Date(row.created_at).getTime() / 1000,
    updated_at: new Date(row.updated_at).getTime() / 1000,
    expires_at: new Date(row.expires_at).getTime() / 1000,
  };
}

export async function listCloudTaskHistory(sql, owner, options) {
  const { limit, offset, state } = options;
  const rows = state
    ? await sql`SELECT task_id,operation,state,created_at,updated_at,expires_at
        FROM veer_cloud_tasks WHERE owner=${owner} AND state=${state}
        ORDER BY created_at DESC, task_id DESC LIMIT ${limit} OFFSET ${offset}`
    : await sql`SELECT task_id,operation,state,created_at,updated_at,expires_at
        FROM veer_cloud_tasks WHERE owner=${owner}
        ORDER BY created_at DESC, task_id DESC LIMIT ${limit} OFFSET ${offset}`;
  return rows.map(toTaskHistoryItem);
}
