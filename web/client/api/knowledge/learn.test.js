import test from "node:test";
import assert from "node:assert/strict";
import handler from "./learn.js";

function mockResponse() {
  return {
    statusCode: 200,
    headers: {},
    body: "",
    setHeader(name, value) { this.headers[name] = value; },
    end(value = "") { this.body = value; return value; },
  };
}

test("learning endpoint rejects missing bearer authentication before research", async () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  delete process.env.VEER_CLOUD_API_TOKEN;
  try {
    const res = mockResponse();
    await handler({ method: "POST", headers: {}, body: { topic: "AI safety" } }, res);
    assert.equal(res.statusCode, 401);
    assert.equal(JSON.parse(res.body).ok, false);
    assert.equal(res.headers["Cache-Control"], "no-store");
  } finally {
    if (previous === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous;
  }
});

test("learning endpoint supports preflight and rejects unsupported methods", async () => {
  const preflight = mockResponse();
  await handler({ method: "OPTIONS", headers: {} }, preflight);
  assert.equal(preflight.statusCode, 204);

  const get = mockResponse();
  await handler({ method: "GET", headers: {} }, get);
  assert.equal(get.statusCode, 405);
  assert.equal(get.headers.Allow, "POST, OPTIONS");
});

test("learning endpoint rejects invalid topics and owner overrides after authentication", async () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  const token = "v".repeat(40);
  process.env.VEER_CLOUD_API_TOKEN = token;
  try {
    const invalid = mockResponse();
    await handler({ method: "POST", headers: { authorization: "Bearer " + token }, body: { topic: " " } }, invalid);
    assert.equal(invalid.statusCode, 400);

    const override = mockResponse();
    await handler({
      method: "POST",
      headers: { authorization: "Bearer " + token },
      body: { topic: "AI safety", owner: "attacker" },
    }, override);
    assert.equal(override.statusCode, 400);
  } finally {
    if (previous === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous;
  }
});

test("learning endpoint rejects oversized request bodies", async () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  const token = "v".repeat(40);
  process.env.VEER_CLOUD_API_TOKEN = token;
  try {
    const res = mockResponse();
    await handler({
      method: "POST",
      headers: { authorization: "Bearer " + token },
      body: "x".repeat(2049),
    }, res);
    assert.equal(res.statusCode, 413);
  } finally {
    if (previous === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous;
  }
});
