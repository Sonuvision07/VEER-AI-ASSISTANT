import test from "node:test";
import assert from "node:assert/strict";
import { createCipheriv, randomBytes } from "node:crypto";
import { configuredProviders, configuredProvidersWithVault, selectedProvider, decryptProviderCredential, providerVaultHealth } from "../dist/providers.js";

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

test("automatic provider fallback keeps the selected provider first", async () => {
  const { providerFallbackOrder } = await import("../dist/providers.js");
  const providers = [
    { id: "gemini", key: "g", model: "m" },
    { id: "groq", key: "r", model: "m" },
    { id: "openai", key: "o", model: "m" }
  ];
  process.env.VEER_DEFAULT_PROVIDER = "groq";
  assert.deepEqual(providerFallbackOrder(providers).map(provider => provider.id), ["groq", "gemini", "openai"]);
});

test("explicit provider fallback order contains only the explicitly requested provider", async () => {
  const { providerFallbackOrder } = await import("../dist/providers.js");
  const providers = [
    { id: "gemini", key: "g", model: "m" },
    { id: "groq", key: "r", model: "m" }
  ];
  assert.deepEqual(providerFallbackOrder(providers, "groq").map(provider => provider.id), ["groq"]);
});

test("vault credential decrypts only with the correct AES-GCM key and metadata", () => {
  const secret = randomBytes(32);
  const iv = randomBytes(12);
  const cipher = createCipheriv("aes-256-gcm", secret, iv);
  const encrypted = Buffer.concat([cipher.update("test-provider-secret", "utf8"), cipher.final()]);
  const payload = encrypted.toString("hex");
  const tag = cipher.getAuthTag().toString("hex");
  assert.equal(
    decryptProviderCredential(payload, iv.toString("hex"), tag, secret.toString("hex")),
    "test-provider-secret"
  );
  const tamperedTag = (tag[0] === "0" ? "1" : "0") + tag.slice(1);
  assert.throws(
    () => decryptProviderCredential(payload, iv.toString("hex"), tamperedTag, secret.toString("hex"))
  );
});

test("vault credential rejects malformed encryption metadata before decrypting", () => {
  const secret = "a".repeat(64);
  assert.throws(() => decryptProviderCredential("zz", "00".repeat(12), "00".repeat(16), secret), /payload/);
  assert.throws(() => decryptProviderCredential("aa", "00", "00".repeat(16), secret), /IV/);
  assert.throws(() => decryptProviderCredential("aa", "00".repeat(12), "00", secret), /authentication tag/);
  assert.throws(() => decryptProviderCredential("aa", "00".repeat(12), "00".repeat(16), "short"), /encryption key/);
});

test("vault health reports disabled without exposing configuration details", async () => withCleanEnvironment(async () => {
  const health = await providerVaultHealth();
  assert.equal(health.status, "disabled");
  assert.equal(health.savedProviderCount, 0);
  assert.equal(typeof health.message, "string");
}));

test("vault health requires an authenticated owner before inspecting saved credentials", async () => withCleanEnvironment(async () => {
  process.env.DATABASE_URL = "postgres://not-used";
  const anonymous = await providerVaultHealth();
  assert.equal(anonymous.status, "disabled");
  assert.equal(anonymous.savedProviderCount, 0);
  const owner = await providerVaultHealth("owner-123");
  assert.equal(owner.status, "misconfigured");
  assert.equal(owner.savedProviderCount, 0);
  assert.equal(owner.message.includes("postgres"), false);
}));

test("provider vault does not load a saved owner credential without an owner identity", async () => withCleanEnvironment(async () => {
  process.env.DATABASE_URL = "postgres://not-used";
  process.env.GROQ_API_KEY = "environment-secret";
  const providers = await configuredProvidersWithVault();
  assert.deepEqual(providers.map(provider => provider.id), ["groq"]);
  assert.equal(providers[0].key, "environment-secret");
}));
