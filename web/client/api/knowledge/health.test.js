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
