import test from "node:test";
import assert from "node:assert/strict";
import { createCipheriv, randomBytes } from "node:crypto";
import { configuredProviders, configuredProvidersWithVault, selectedProvider, decryptProviderCredential } from "../dist/providers.js";

const envNames = ["GEMINI_API_KEY","GROQ_API_KEY","OPENROUTER_API_KEY","OPENAI_API_KEY","XAI_API_KEY","VEER_DEFAULT_PROVIDER","DATABASE_URL","POSTGRES_URL","VEER_CREDENTIAL_ENCRYPTION_KEY"];
function cleanEnv(run) {
  const old = Object.fromEntries(envNames.map(name => [name, process.env[name]]));
  for (const name of envNames) delete process.env[name];
  try { return run(); }
  finally { for (const name of envNames) old[name] === undefined ? delete process.env[name] : process.env[name] = old[name]; }
}

test("provider keys are read from server environment only", () => cleanEnv(() => {
  process.env.GROQ_API_KEY = "server-secret";
  const list = configuredProviders();
  assert.equal(list.length, 1);
  assert.equal(list[0].id, "groq");
  assert.equal(list[0].key, "server-secret");
}));

test("vault resolver falls back safely when database is not configured", async () => cleanEnv(async () => {
  process.env.GEMINI_API_KEY = "environment-secret";
  const list = await configuredProvidersWithVault();
  assert.equal(list.length, 1);
  assert.equal(list[0].id, "gemini");
}));

test("provider selection uses supplied vault-resolved providers", () => cleanEnv(() => {
  process.env.VEER_DEFAULT_PROVIDER = "openai";
  const list = [{id:"groq",key:"g",model:"m"},{id:"openai",key:"o",model:"m"}];
  assert.equal(selectedProvider(list)?.id, "openai");
}));

test("AES-256-GCM credential decrypts with valid metadata and rejects tampering", () => {
  const key = randomBytes(32), iv = randomBytes(12);
  const cipher = createCipheriv("aes-256-gcm", key, iv);
  const encrypted = Buffer.concat([cipher.update("provider-secret","utf8"),cipher.final()]);
  const tag = cipher.getAuthTag();
  assert.equal(decryptProviderCredential(encrypted.toString("hex"),iv.toString("hex"),tag.toString("hex"),key.toString("hex")),"provider-secret");
  const badTag = Buffer.from(tag); badTag[0] ^= 1;
  assert.throws(()=>decryptProviderCredential(encrypted.toString("hex"),iv.toString("hex"),badTag.toString("hex"),key.toString("hex")));
});

test("AES-256-GCM credential rejects malformed metadata", () => {
  assert.throws(()=>decryptProviderCredential("zz","00".repeat(12),"00".repeat(16),"a".repeat(64)),/payload/);
  assert.throws(()=>decryptProviderCredential("aa","00","00".repeat(16),"a".repeat(64)),/IV/);
  assert.throws(()=>decryptProviderCredential("aa","00".repeat(12),"00","a".repeat(64)),/authentication tag/);
  assert.throws(()=>decryptProviderCredential("aa","00".repeat(12),"00".repeat(16),"short"),/encryption key/);
});
