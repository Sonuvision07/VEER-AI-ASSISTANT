import test from "node:test";
import assert from "node:assert/strict";
import handler, { createKnowledgeListHandler } from "./list.js";

function mockResponse() {
  return {
    statusCode: 200,
    headers: {},
    body: "",
    setHeader(name, value) { this.headers[name] = value; },
    end(value = "") { this.body = value; return value; },
  };
}

test("list endpoint rejects missing bearer authentication before listing knowledge", async () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  delete process.env.VEER_CLOUD_API_TOKEN;
  try {
    const res = mockResponse();
    await handler({ method: "POST", headers: {}, body: {} }, res);
    assert.equal(res.statusCode, 401);
    assert.equal(JSON.parse(res.body).ok, false);
    assert.equal(res.headers["Cache-Control"], "no-store");
  } finally {
    if (previous === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous;
  }
});

test("list endpoint supports preflight and rejects unsupported methods", async () => {
  const preflight = mockResponse();
  await handler({ method: "OPTIONS", headers: {} }, preflight);
  assert.equal(preflight.statusCode, 204);

  const get = mockResponse();
  await handler({ method: "GET", headers: {} }, get);
  assert.equal(get.statusCode, 405);
  assert.equal(get.headers.Allow, "POST, OPTIONS");
});

test("list endpoint derives owner from authentication and returns review evidence fields", async () => {
  const calls = [];
  const listHandler = createKnowledgeListHandler({
    authenticateRequest: () => "authenticated-owner",
    listKnowledgeRecords: async (owner, options) => {
      calls.push({ owner, options });
      return [{
        knowledge_id: "123e4567-e89b-12d3-a456-426614174000",
        topic: "Electrical safety",
        summary: "Isolate power before maintenance.",
        sources: [{ title: "Safety guide", url: "https://example.com/safety", snippet: "Isolate before work." }],
        confidence: 0.8,
        created_at: "2026-11-29T00:00:00.000Z",
        last_verified_at: null,
        review_status: "needs_review",
        review_after: "2026-12-29T00:00:00.000Z",
        stale: 0,
      }];
    },
  });
  const res = mockResponse();
  await listHandler({ method: "POST", headers: {}, body: {} }, res);

  assert.equal(res.statusCode, 200);
  assert.deepEqual(calls, [{ owner: "authenticated-owner", options: { limit: 20 } }]);
  const payload = JSON.parse(res.body);
  assert.equal(payload.ok, true);
  assert.deepEqual(payload.knowledge[0], {
    id: "123e4567-e89b-12d3-a456-426614174000",
    topic: "Electrical safety",
    summary: "Isolate power before maintenance.",
    sources: [{ title: "Safety guide", url: "https://example.com/safety", snippet: "Isolate before work." }],
    confidence: 0.8,
    created_at: "2026-11-29T00:00:00.000Z",
    last_verified_at: null,
    review_status: "needs_review",
    review_after: "2026-12-29T00:00:00.000Z",
    stale: false,
  });
});

test("list endpoint rejects client-supplied owner overrides and non-empty bodies", async () => {
  let listCalled = false;
  const listHandler = createKnowledgeListHandler({
    authenticateRequest: () => "authenticated-owner",
    listKnowledgeRecords: async () => { listCalled = true; return []; },
  });
  for (const body of [{ owner: "attacker" }, { limit: 1 }, []]) {
    const res = mockResponse();
    await listHandler({ method: "POST", headers: {}, body }, res);
    assert.equal(res.statusCode, 400);
  }
  assert.equal(listCalled, false);
});

test("list endpoint rejects oversized and malformed raw JSON bodies", async () => {
  const listHandler = createKnowledgeListHandler({
    authenticateRequest: () => "authenticated-owner",
    listKnowledgeRecords: async () => [],
  });
  const oversized = mockResponse();
  await listHandler({ method: "POST", headers: {}, body: "x".repeat(513) }, oversized);
  assert.equal(oversized.statusCode, 413);

  const malformed = mockResponse();
  await listHandler({ method: "POST", headers: {}, body: "{" }, malformed);
  assert.equal(malformed.statusCode, 400);
});
