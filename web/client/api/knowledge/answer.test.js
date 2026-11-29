import test from "node:test";
import assert from "node:assert/strict";
import { validateAnswerInput } from "./answer.js";

test("normalizes a valid question", () => {
  assert.deepEqual(validateAnswerInput({ query: "  How does VEER learn?  " }), {
    query: "How does VEER learn?",
  });
});

test("rejects empty, oversized and unsupported answer requests", () => {
  assert.throws(() => validateAnswerInput({ query: " " }), /1 to 500/);
  assert.throws(() => validateAnswerInput({ query: "x".repeat(501) }), /1 to 500/);
  assert.throws(() => validateAnswerInput({ query: "hello", owner: "attacker" }), /1 to 500/);
  assert.throws(() => validateAnswerInput([]), /1 to 500/);
});

import handler from "./answer.js";

function mockResponse() {
  return {
    statusCode: 200,
    headers: {},
    body: "",
    setHeader(name, value) { this.headers[name] = value; },
    end(value = "") { this.body = value; return value; },
  };
}

test("answer endpoint rejects missing bearer authentication before accessing knowledge", async () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  delete process.env.VEER_CLOUD_API_TOKEN;
  try {
    const res = mockResponse();
    await handler({ method: "POST", headers: {}, body: { query: "hello" } }, res);
    assert.equal(res.statusCode, 401);
    assert.equal(JSON.parse(res.body).ok, false);
    assert.equal(res.headers["Cache-Control"], "no-store");
  } finally {
    if (previous === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous;
  }
});

test("answer endpoint handles preflight without credentials and rejects other methods", async () => {
  const preflight = mockResponse();
  await handler({ method: "OPTIONS", headers: {} }, preflight);
  assert.equal(preflight.statusCode, 204);

  const get = mockResponse();
  await handler({ method: "GET", headers: {} }, get);
  assert.equal(get.statusCode, 405);
  assert.equal(get.headers.Allow, "POST, OPTIONS");
});

test("answer endpoint rejects oversized raw JSON after authentication", async () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  const token = "v".repeat(40);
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

test("answer endpoint rejects client-supplied owner overrides", async () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  const token = "v".repeat(40);
  process.env.VEER_CLOUD_API_TOKEN = token;
  try {
    const res = mockResponse();
    await handler({
      method: "POST",
      headers: { authorization: "Bearer " + token },
      body: { query: "hello", owner: "attacker" },
    }, res);
    assert.equal(res.statusCode, 400);
    assert.match(JSON.parse(res.body).error, /1 to 500/);
  } finally {
    if (previous === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous;
  }
});
