import test from "node:test";
import assert from "node:assert/strict";
import { configuredProviders, configuredProvidersWithVault, selectedProvider } from "../dist/providers.js";

const names = ["GEMINI_API_KEY","GROQ_API_KEY","OPENROUTER_API_KEY","OPENAI_API_KEY","XAI_API_KEY","VEER_DEFAULT_PROVIDER","DATABASE_URL","POSTGRES_URL","VEER_CREDENTIAL_ENCRYPTION_KEY"];
function withCleanEnvironment(run) {
  const previous = Object.fromEntries(names.map(name => [name, process.env[name]]));
  for (const name of names) delete process.env[name];
  try { return run(); }
  finally {
    for (const name of names) {
      if (previous[name] === undefined) delete process.env[name];
      else process.env[name] = previous[name];
    }
  }
}

test("provider keys are read from server environment only", () => withCleanEnvironment(() => {
  process.env.GROQ_API_KEY = "server-secret";
  const providers = configuredProviders();
  assert.equal(providers.length, 1);
  assert.equal(providers[0].id, "groq");
  assert.equal(providers[0].key, "server-secret");
}));

test("vault resolver safely falls back to environment providers when database is not configured", async () => withCleanEnvironment(async () => {
  process.env.GEMINI_API_KEY = "environment-secret";
  const providers = await configuredProvidersWithVault();
  assert.equal(providers.length, 1);
  assert.equal(providers[0].id, "gemini");
  assert.equal(providers[0].key, "environment-secret");
}));

test("selected provider honors configured default and falls back when unavailable", () => withCleanEnvironment(() => {
  const providers = [
    { id: "groq", key: "g", model: "m" },
    { id: "openai", key: "o", model: "m" }
  ];
  process.env.VEER_DEFAULT_PROVIDER = "openai";
  assert.equal(selectedProvider(providers)?.id, "openai");
  process.env.VEER_DEFAULT_PROVIDER = "xai";
  assert.equal(selectedProvider(providers)?.id, "groq");
}));
