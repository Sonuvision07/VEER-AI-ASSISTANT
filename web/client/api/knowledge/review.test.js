import test from "node:test";
import assert from "node:assert/strict";
import handler from "./review.js";

function mockResponse() {
  return {
    statusCode: 200,
    headers: {},
    body: "",
    setHeader(name, value) { this.headers[name] = value; },
    end(value = "") { this.body = value; return value; },
  };
}

test("review endpoint rejects missing bearer authentication before database access", async () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  delete process.env.VEER_CLOUD_API_TOKEN;
  try {
    const res = mockResponse();
    await handler({ method: "POST", headers: {}, body: {
      knowledge_id: "123e4567-e89b-12d3-a456-426614174000", review_status: "verified",
    } }, res);
    assert.equal(res.statusCode, 401);
    assert.equal(res.headers["Cache-Control"], "no-store");
  } finally {
    if (previous === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous;
  }
});

test("review endpoint supports preflight and rejects unsupported methods", async () => {
  const options = mockResponse();
  await handler({ method: "OPTIONS", headers: {} }, options);
  assert.equal(options.statusCode, 204);
  const get = mockResponse();
  await handler({ method: "GET", headers: {} }, get);
  assert.equal(get.statusCode, 405);
  assert.equal(get.headers.Allow, "POST, OPTIONS");
});

test("review endpoint validates record ID, review status and rejects owner overrides", async () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  const token = "review-test-token".padEnd(40, "x");
  process.env.VEER_CLOUD_API_TOKEN = token;
  try {
    const headers = { authorization: "Bearer " + token };
    for (const body of [
      { knowledge_id: "not-a-uuid", review_status: "verified" },
      { knowledge_id: "------------------------------------", review_status: "verified" },
      { knowledge_id: "123e4567-e89b-12d3-a456-426614174000", review_status: "approved" },
      { knowledge_id: "123e4567-e89b-12d3-a456-426614174000", review_status: "verified", owner: "attacker" },
    ]) {
      const res = mockResponse();
      await handler({ method: "POST", headers, body }, res);
      assert.equal(res.statusCode, 400);
    }
  } finally {
    if (previous === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous;
  }
});

test("review endpoint rejects oversized request bodies", async () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  const token = "review-test-token".padEnd(40, "x");
  process.env.VEER_CLOUD_API_TOKEN = token;
  try {
    const res = mockResponse();
    await handler({ method: "POST", headers: { authorization: "Bearer " + token }, body: "x".repeat(2049) }, res);
    assert.equal(res.statusCode, 413);
  } finally {
    if (previous === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous;
  }
});
