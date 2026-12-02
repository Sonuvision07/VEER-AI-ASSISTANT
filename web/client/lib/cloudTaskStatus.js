const TASK_ID = /^[A-Za-z0-9_-]{16,64}$/;
const PLANS = {
  health: ["Validate request", "Check cloud runtime", "Return health result"],
  list_workspace: ["Validate request", "Read isolated workspace index", "Return file metadata"],
  create_text_file: ["Validate file path and content", "Wait for exact-action approval", "Create file once", "Confirm saved file metadata"],
  open_url: ["Validate HTTPS destination", "Wait for exact-action approval", "Return launch instruction to the client"],
};
const PROGRESS = {
  pending_approval: { percent: 0, label: "Waiting for approval", terminal: false },
  queued: { percent: 10, label: "Queued", terminal: false },
  running: { percent: 50, label: "Executing", terminal: false },
  completed: { percent: 100, label: "Completed", terminal: true },
  failed: { percent: null, label: "Failed", terminal: true },
  cancelled: { percent: null, label: "Cancelled", terminal: true },
  expired: { percent: null, label: "Expired", terminal: true },
};

export function buildCloudTaskPlan(operation) {
  const steps = PLANS[operation];
  if (!steps) return null;
  return steps.map((title, index) => ({ step: index + 1, title }));
}

export function toCloudTaskStatus(row) {
  if (!row || !TASK_ID.test(row.task_id || "") || !PROGRESS[row.state]) return null;
  return {
    task_id: row.task_id,
    operation: row.operation,
    state: row.state,
    progress: PROGRESS[row.state],
    plan: buildCloudTaskPlan(row.operation),
    created_at: new Date(row.created_at).getTime() / 1000,
    updated_at: new Date(row.updated_at).getTime() / 1000,
    expires_at: new Date(row.expires_at).getTime() / 1000,
  };
}

export async function getCloudTaskStatus(sql, owner, taskId) {
  if (typeof taskId !== "string" || !TASK_ID.test(taskId)) return null;
  await sql`UPDATE veer_cloud_tasks SET state='expired',updated_at=NOW(),error='Task expired'\n    WHERE task_id=${taskId} AND owner=${owner} AND state IN ('pending_approval','queued') AND expires_at<=NOW()`;\n  const rows = await sql`SELECT task_id,operation,state,created_at,updated_at,expires_at
    FROM veer_cloud_tasks WHERE task_id=${taskId} AND owner=${owner} LIMIT 1`;
  return rows.length ? toCloudTaskStatus(rows[0]) : null;
}
