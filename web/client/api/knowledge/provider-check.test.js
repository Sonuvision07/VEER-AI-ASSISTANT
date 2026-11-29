import test from "node:test";
import assert from "node:assert/strict";
import handler from "./provider-check.js";

function createResponse() {
  return {
    statusCode: 200,
    headers: {},
    body: "",
    setHeader(name, value) { this.headers[name] = value; },
    end(value = "") { this.body = value; return this; },
  };
}

test("provider check rejects requests without bearer authentication", async () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  delete process.env.VEER_CLOUD_API_TOKEN;
  const res = createResponse();
  try {
    await handler({ method: "POST", headers: {} }, res);
    assert.equal(res.statusCode, 401);
    assert.match(JSON.parse(res.body).error, /authentication required/i);
    assert.equal(res.headers["Cache-Control"], "no-store");
  } finally {
    if (previous === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous;
  }
});

test("provider check rejects an incorrect bearer token without calling a provider", async () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  process.env.VEER_CLOUD_API_TOKEN = "c".repeat(40);
  const res = createResponse();
  try {
    await handler({
      method: "POST",
      headers: { authorization: "Bearer " + "w".repeat(40) },
    }, res);
    assert.equal(res.statusCode, 401);
    assert.match(JSON.parse(res.body).error, /invalid cloud bearer credential/i);
    assert.equal(res.headers["Cache-Control"], "no-store");
  } finally {
    if (previous === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous;
  }
});

test("provider check rejects unsupported methods", async () => {
  const res = createResponse();
  await handler({ method: "GET", headers: {} }, res);
  assert.equal(res.statusCode, 405);
  assert.equal(res.headers.Allow, "POST, OPTIONS");
});

test("provider check answers CORS preflight without authentication", async () => {
  const res = createResponse();
  await handler({ method: "OPTIONS", headers: {} }, res);
  assert.equal(res.statusCode, 204);
  assert.equal(res.headers["Access-Control-Allow-Methods"], "POST, OPTIONS");
  assert.equal(res.headers["Cache-Control"], "no-store");
});


test("provider check reports missing provider configuration without exposing credentials", async () => {
  const names = ["VEER_CLOUD_API_TOKEN", "GEMINI_API_KEY", "GROQ_API_KEY", "OPENROUTER_API_KEY"];
  const previous = Object.fromEntries(names.map((name) => [name, process.env[name]]));
  process.env.VEER_CLOUD_API_TOKEN = "v".repeat(40);
  for (const name of names.slice(1)) delete process.env[name];
  const res = createResponse();
  try {
    await handler({ method: "POST", headers: { authorization: "Bearer " + "v".repeat(40) } }, res);
    assert.equal(res.statusCode, 503);
    const payload = JSON.parse(res.body);
    assert.equal(payload.ok, false);
    assert.match(payload.error, /no research ai provider is configured/i);
    assert.equal(JSON.stringify(payload).includes("vvvv"), false);
  } finally {
    for (const name of names) {
      if (previous[name] === undefined) delete process.env[name];
      else process.env[name] = previous[name];
    }
  }
});
