import test from "node:test";
import assert from "node:assert/strict";
import { buildCloudTaskPlan, getCloudTaskStatus, toCloudTaskStatus } from "../lib/cloudTaskStatus.js";

test("cloud task plans are bounded and operation-specific", () => {
  assert.deepEqual(buildCloudTaskPlan("create_text_file").map((step) => step.title), [
    "Validate file path and content", "Wait for exact-action approval", "Create file once", "Confirm saved file metadata",
  ]);
  assert.equal(buildCloudTaskPlan("unsupported"), null);
});

test("status projection reports coarse progress without exposing private task data", () => {
  const status = toCloudTaskStatus({
    task_id: "task_1234567890123456", operation: "create_text_file", state: "pending_approval",
    created_at: "2026-12-02T10:00:00.000Z", updated_at: "2026-12-02T10:00:01.000Z",
    expires_at: "2026-12-02T10:15:00.000Z", payload: { content: "secret" }, result: { text: "private" }, error: "private",
  });
  assert.equal(status.progress.label, "Waiting for approval");
  assert.equal(status.progress.percent, 0);
  assert.equal(status.plan.length, 4);
  assert.deepEqual(Object.keys(status).sort(), ["created_at", "expires_at", "operation", "plan", "progress", "state", "task_id", "updated_at"]);
  assert.ok(!JSON.stringify(status).includes("secret"));
  assert.ok(!JSON.stringify(status).includes("private"));
});

test("completed and failed states never imply the same progress result", () => {
  const row = { task_id: "task_1234567890123456", operation: "health", created_at: "2026-12-02T10:00:00Z", updated_at: "2026-12-02T10:00:01Z", expires_at: "2026-12-02T10:15:00Z" };
  assert.deepEqual(toCloudTaskStatus({ ...row, state: "completed" }).progress, { percent: 100, label: "Completed", terminal: true });
  assert.deepEqual(toCloudTaskStatus({ ...row, state: "failed" }).progress, { percent: null, label: "Failed", terminal: true });
});

test("status lookup is owner-scoped and returns no private columns", async () => {
  let captured;
  const sql = async (strings, ...values) => {
    captured = { text: strings.join("?"), values };
    return [{ task_id: "task_1234567890123456", operation: "health", state: "queued", created_at: "2026-12-02T10:00:00Z", updated_at: "2026-12-02T10:00:01Z", expires_at: "2026-12-02T10:15:00Z" }];
  };
  const status = await getCloudTaskStatus(sql, "owner-1", "task_1234567890123456");
  assert.deepEqual(captured.values, ["task_1234567890123456", "owner-1"]);
  assert.match(captured.text, /WHERE task_id=\? AND owner=\?/);
  assert.match(captured.text, /SELECT task_id,operation,state,created_at,updated_at,expires_at/);
  assert.equal(status.progress.percent, 10);
});
