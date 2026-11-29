import test from "node:test";
import assert from "node:assert/strict";
import handler from "./review.js";
import { CloudTaskError } from "../../lib/cloudTaskStore.js";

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

import { createKnowledgeReviewHandler } from "./review.js";

const validReviewBody = {
  knowledge_id: "123e4567-e89b-12d3-a456-426614174000",
  review_status: "verified",
};

test("review endpoint returns not found when record does not belong to authenticated owner", async () => {
  const calls = [];
  const reviewHandler = createKnowledgeReviewHandler({
    authenticateRequest: () => "owner-authenticated",
    updateReviewRecord: async (...args) => { calls.push(args); return null; },
  });
  const res = mockResponse();
  await reviewHandler({ method: "POST", headers: {}, body: validReviewBody }, res);
  assert.equal(res.statusCode, 404);
  assert.equal(JSON.parse(res.body).error, "Knowledge item not found");
  assert.deepEqual(calls, [["owner-authenticated", validReviewBody.knowledge_id, "verified"]]);
});

test("review endpoint returns the updated record for the authenticated owner", async () => {
  const reviewHandler = createKnowledgeReviewHandler({
    authenticateRequest: () => "owner-authenticated",
    updateReviewRecord: async (owner, id, status) => ({
      knowledge_id: id, owner, review_status: status, last_verified_at: "2026-11-29T05:00:00.000Z",
    }),
  });
  const res = mockResponse();
  await reviewHandler({ method: "POST", headers: {}, body: validReviewBody }, res);
  assert.equal(res.statusCode, 200);
  const payload = JSON.parse(res.body);
  assert.equal(payload.knowledge.owner, "owner-authenticated");
  assert.equal(payload.knowledge.review_status, "verified");
});

test("review endpoint hides unexpected database errors from clients", async () => {
  const reviewHandler = createKnowledgeReviewHandler({
    authenticateRequest: () => "owner-authenticated",
    updateReviewRecord: async () => { throw new Error("sensitive database details"); },
  });
  const res = mockResponse();
  await reviewHandler({ method: "POST", headers: {}, body: validReviewBody }, res);
  assert.equal(res.statusCode, 500);
  assert.equal(JSON.parse(res.body).error, "Knowledge review is temporarily unavailable");
  assert.doesNotMatch(res.body, /sensitive database details/);
});

test("review endpoint accepts valid raw JSON and rejects malformed or non-object JSON", async () => {
  let updateCalls = 0;
  const reviewHandler = createKnowledgeReviewHandler({
    authenticateRequest: () => "owner-authenticated",
    updateReviewRecord: async (owner, id, status) => {
      updateCalls += 1;
      return { knowledge_id: id, review_status: status };
    },
  });

  const valid = mockResponse();
  await reviewHandler({ method: "POST", headers: {}, body: JSON.stringify(validReviewBody) }, valid);
  assert.equal(valid.statusCode, 200);
  assert.equal(updateCalls, 1);

  for (const body of ["{", "[]", "null", '"verified"']) {
    const res = mockResponse();
    await reviewHandler({ method: "POST", headers: {}, body }, res);
    assert.equal(res.statusCode, 400);
  }
  assert.equal(updateCalls, 1);
});

test("review endpoint enforces the body limit for parsed object payloads", async () => {
  let updateCalled = false;
  const reviewHandler = createKnowledgeReviewHandler({
    authenticateRequest: () => "owner-authenticated",
    updateReviewRecord: async () => { updateCalled = true; return null; },
  });
  const res = mockResponse();
  await reviewHandler({
    method: "POST",
    headers: {},
    body: {
      ...validReviewBody,
      extra: "x".repeat(2 * 1024),
    },
  }, res);
  assert.equal(res.statusCode, 400);
  assert.equal(updateCalled, false);
});


test("review endpoint never writes when authentication fails", async () => {
  let updateCalled = false;
  const reviewHandler = createKnowledgeReviewHandler({
    authenticateRequest: () => { throw new CloudTaskError("Authentication required", 401); },
    updateReviewRecord: async () => { updateCalled = true; return null; },
  });
  const res = mockResponse();
  await reviewHandler({ method: "POST", headers: {}, body: validReviewBody }, res);
  assert.equal(res.statusCode, 401);
  assert.equal(JSON.parse(res.body).error, "Authentication required");
  assert.equal(res.headers["Cache-Control"], "no-store");
  assert.equal(updateCalled, false);
});


test("review endpoint authenticates before parsing malformed or oversized bodies", async () => {
  let updateCalled = false;
  const reviewHandler = createKnowledgeReviewHandler({
    authenticateRequest: () => { throw new CloudTaskError("Authentication required", 401); },
    updateReviewRecord: async () => { updateCalled = true; return null; },
  });
  for (const body of ["{", "x".repeat(2 * 1024 + 1)]) {
    const res = mockResponse();
    await reviewHandler({ method: "POST", headers: {}, body }, res);
    assert.equal(res.statusCode, 401);
    assert.equal(JSON.parse(res.body).error, "Authentication required");
    assert.equal(res.headers["Cache-Control"], "no-store");
  }
  assert.equal(updateCalled, false);
});
