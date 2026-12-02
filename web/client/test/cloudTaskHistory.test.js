import test from "node:test";
import assert from "node:assert/strict";
import { listCloudTaskHistory, parseTaskHistoryQuery, toTaskHistoryItem } from "../lib/cloudTaskHistory.js";

test("task history query applies safe defaults and validates bounded pagination", () => {
  assert.deepEqual(parseTaskHistoryQuery({}), { limit: 20, offset: 0, state: null });
  assert.deepEqual(parseTaskHistoryQuery({ limit: "50", offset: "100", state: "failed" }), {
    limit: 50, offset: 100, state: "failed",
  });
  for (const query of [{ limit: "0" }, { limit: "51" }, { offset: "-1" }, { offset: "10001" }, { limit: "1.5" }, { state: "unknown" }]) {
    assert.throws(() => parseTaskHistoryQuery(query));
  }
});

test("task history projection excludes payload, result, errors and approval material", () => {
  const item = toTaskHistoryItem({
    task_id: "task_1234567890123456", operation: "create_text_file", state: "completed",
    created_at: "2026-12-02T10:00:00.000Z", updated_at: "2026-12-02T10:01:00.000Z",
    expires_at: "2026-12-02T10:15:00.000Z", payload: { secret: "do-not-return" },
    result: { content: "private" }, error: "sensitive detail", payload_sha256: "hash",
  });
  assert.deepEqual(Object.keys(item).sort(), ["created_at", "expires_at", "operation", "state", "task_id", "updated_at"]);
  assert.equal(item.state, "completed");
  assert.equal(item.created_at, 1796205600);
  assert.ok(!JSON.stringify(item).includes("private"));
  assert.ok(!JSON.stringify(item).includes("secret"));
});

test("task history query is owner-scoped, ordered and bounded", async () => {
  let captured;
  const sql = async (strings, ...values) => {
    captured = { text: strings.join("?"), values };
    return [{
      task_id: "task_1234567890123456", operation: "health", state: "completed",
      created_at: "2026-12-02T10:00:00.000Z", updated_at: "2026-12-02T10:00:01.000Z",
      expires_at: "2026-12-02T10:15:00.000Z",
    }];
  };
  const result = await listCloudTaskHistory(sql, "owner-1", { limit: 10, offset: 5, state: "completed" });
  assert.deepEqual(captured.values, ["owner-1", "completed", 10, 5]);
  assert.match(captured.text, /ORDER BY created_at DESC, task_id DESC LIMIT \? OFFSET \?/);
  assert.equal(result.length, 1);
  assert.equal(result[0].state, "completed");
});
