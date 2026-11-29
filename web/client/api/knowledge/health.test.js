import test from "node:test";
import assert from "node:assert/strict";
import { getKnowledgeHealth } from "./health.js";

test("reports readiness without exposing secret values", async () => {
  const secret = "x".repeat(40);
  const health = await getKnowledgeHealth({
    env: {
      VEER_CLOUD_API_TOKEN: secret,
      DATABASE_URL: "postgres://private",
      GEMINI_API_KEY: "gemini-secret",
      GROQ_API_KEY: "",
    },
    databaseFactory: () => async () => [{ veer_health_check: 1 }],
  });
  assert.deepEqual(health, {
    ok: true,
    checks: {
      database: "ready",
      cloudAuth: "configured",
      aiProviders: ["gemini"],
      hasAiProvider: true,
    },
  });
  assert.equal(JSON.stringify(health).includes(secret), false);
  assert.equal(JSON.stringify(health).includes("gemini-secret"), false);
});

test("reports missing configuration without attempting a database connection", async () => {
  let called = false;
  const health = await getKnowledgeHealth({
    env: {},
    databaseFactory: () => { called = true; throw new Error("must not run"); },
  });
  assert.equal(called, false);
  assert.equal(health.ok, false);
  assert.equal(health.checks.database, "missing");
  assert.equal(health.checks.cloudAuth, "missing");
  assert.deepEqual(health.checks.aiProviders, []);
});

test("reports database connection failure safely", async () => {
  const health = await getKnowledgeHealth({
    env: { DATABASE_URL: "postgres://private", VEER_CLOUD_API_TOKEN: "x".repeat(32), GROQ_API_KEY: "secret" },
    databaseFactory: () => async () => { throw new Error("private database error"); },
  });
  assert.equal(health.ok, false);
  assert.equal(health.checks.database, "unavailable");
  assert.equal(JSON.stringify(health).includes("private database error"), false);
});

function createResponse() {
  return {
    statusCode: 200,
    headers: {},
    body: "",
    setHeader(name, value) { this.headers[name] = value; },
    end(value = "") { this.body = value; return this; },
  };
}

test("health route rejects requests without bearer authentication", async () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  delete process.env.VEER_CLOUD_API_TOKEN;
  const res = createResponse();
  try {
    await (await import("./health.js")).default({ method: "GET", headers: {} }, res);
    assert.equal(res.statusCode, 401);
    assert.match(JSON.parse(res.body).error, /authentication required/i);
    assert.equal(res.headers["Cache-Control"], "no-store");
  } finally {
    if (previous === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous;
  }
});

test("health route rejects unsupported methods", async () => {
  const res = createResponse();
  await (await import("./health.js")).default({ method: "POST", headers: {} }, res);
  assert.equal(res.statusCode, 405);
  assert.equal(res.headers.Allow, "GET, OPTIONS");
});

test("health route answers CORS preflight without authentication", async () => {
  const res = createResponse();
  await (await import("./health.js")).default({ method: "OPTIONS", headers: {} }, res);
  assert.equal(res.statusCode, 204);
  assert.equal(res.headers["Access-Control-Allow-Methods"], "GET, OPTIONS");
});

test("health route accepts the configured bearer token and returns safe readiness checks", async () => {
  const previousToken = process.env.VEER_CLOUD_API_TOKEN;
  const previousDatabase = process.env.DATABASE_URL;
  const previousPostgres = process.env.POSTGRES_URL;
  process.env.VEER_CLOUD_API_TOKEN = "t".repeat(40);
  delete process.env.DATABASE_URL;
  delete process.env.POSTGRES_URL;
  const res = createResponse();
  try {
    await (await import("./health.js")).default({
      method: "GET",
      headers: { authorization: "Bearer " + process.env.VEER_CLOUD_API_TOKEN },
    }, res);
    assert.equal(res.statusCode, 503);
    const payload = JSON.parse(res.body);
    assert.equal(payload.ok, false);
    assert.equal(payload.checks.cloudAuth, "configured");
    assert.equal(payload.checks.database, "missing");
    assert.deepEqual(payload.checks.aiProviders, []);
    assert.equal(res.headers["Cache-Control"], "no-store");
    assert.equal(res.body.includes(process.env.VEER_CLOUD_API_TOKEN), false);
  } finally {
    if (previousToken === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previousToken;
    if (previousDatabase === undefined) delete process.env.DATABASE_URL;
    else process.env.DATABASE_URL = previousDatabase;
    if (previousPostgres === undefined) delete process.env.POSTGRES_URL;
    else process.env.POSTGRES_URL = previousPostgres;
  }
});

test("health route rejects an incorrect bearer token", async () => {
  const previousToken = process.env.VEER_CLOUD_API_TOKEN;
  process.env.VEER_CLOUD_API_TOKEN = "c".repeat(40);
  const res = createResponse();
  try {
    await (await import("./health.js")).default({
      method: "GET",
      headers: { authorization: "Bearer " + "w".repeat(40) },
    }, res);
    assert.equal(res.statusCode, 401);
    assert.match(JSON.parse(res.body).error, /invalid cloud bearer credential/i);
    assert.equal(res.headers["Cache-Control"], "no-store");
  } finally {
    if (previousToken === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previousToken;
  }
});

test("detects each supported provider and enforces the minimum cloud token length", async () => {
  const base = {
    DATABASE_URL: "postgres://private",
    VEER_CLOUD_API_TOKEN: "t".repeat(31),
    GEMINI_API_KEY: "  ",
    GROQ_API_KEY: "groq-key",
    OPENROUTER_API_KEY: "openrouter-key",
  };
  const health = await getKnowledgeHealth({
    env: base,
    databaseFactory: () => async () => [{ veer_health_check: 1 }],
  });
  assert.equal(health.ok, false);
  assert.equal(health.checks.cloudAuth, "missing");
  assert.deepEqual(health.checks.aiProviders, ["groq", "openrouter"]);
  assert.equal(health.checks.hasAiProvider, true);

  const ready = await getKnowledgeHealth({
    env: { ...base, VEER_CLOUD_API_TOKEN: "t".repeat(32) },
    databaseFactory: () => async () => [{ veer_health_check: 1 }],
  });
  assert.equal(ready.ok, true);
  assert.equal(ready.checks.cloudAuth, "configured");
});
