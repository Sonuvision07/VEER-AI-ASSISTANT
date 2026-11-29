import test from "node:test";
import assert from "node:assert/strict";
import { createCipheriv, randomBytes } from "node:crypto";
import { configuredProviders, configuredProvidersWithVault, selectedProvider, decryptProviderCredential, isRetryableProviderError, providerFallbackOrder, streamGeminiProvider, runWithProviderTimeout, providerCircuitStatus, providerCircuitAllowsAttempt, acquireProviderAttempt, recordProviderSuccess, recordProviderFailure, acquirePersistentProviderAttempt, persistentProviderHealth, resetProviderCircuitsForTests } from "../dist/providers.js";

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

test("fallback retries only transient upstream failures", () => {
  assert.equal(isRetryableProviderError(new Error("Provider request failed (429): busy")), true);
  assert.equal(isRetryableProviderError(new Error("Provider request failed (503): unavailable")), true);
  assert.equal(isRetryableProviderError(new Error("Provider request failed (408): timeout")), true);
  assert.equal(isRetryableProviderError(new Error("Provider request failed (401): invalid key")), false);
  assert.equal(isRetryableProviderError(new Error("Provider request failed (403): policy")), false);
  assert.equal(isRetryableProviderError(new Error("Provider request failed (400): bad request")), false);
  const abort = new Error("cancelled"); abort.name = "AbortError";
  assert.equal(isRetryableProviderError(abort), false);
});
test("fallback order respects explicit selection and excludes incompatible Gemini fallback", () => {
  const list = [
    {id:"gemini",key:"g",model:"m"},
    {id:"groq",key:"g",baseUrl:"https://groq.invalid",model:"m"},
    {id:"openai",key:"o",baseUrl:"https://openai.invalid",model:"m"}
  ];
  assert.deepEqual(providerFallbackOrder(list,"groq",true).map(p=>p.id),["groq","openai"]);
  assert.deepEqual(providerFallbackOrder(list,"groq",false).map(p=>p.id),["groq"]);
  assert.deepEqual(providerFallbackOrder(list,undefined,true).map(p=>p.id),["gemini","groq","openai"]);
});

test("Gemini adapter classifies retryable HTTP failures for fallback", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => new Response("busy", {status:429});
  try {
    await assert.rejects(
      streamGeminiProvider({id:"gemini",key:"test",model:"gemini-test"},"system",[],100,new AbortController().signal,()=>{}),
      error => isRetryableProviderError(error)
    );
  } finally { globalThis.fetch = originalFetch; }
});
test("Gemini adapter emits streamed text from SSE response", async () => {
  const originalFetch = globalThis.fetch;
  const event = 'data: {"candidates":[{"content":{"parts":[{"text":"hello"}]}}]}\\n\\n';
  globalThis.fetch = async () => new Response(event, {status:200,headers:{"Content-Type":"text/event-stream"}});
  const received = [];
  try {
    await streamGeminiProvider({id:"gemini",key:"test",model:"gemini-test"},"system",[],100,new AbortController().signal,text=>received.push(text));
    assert.deepEqual(received,["hello"]);
  } finally { globalThis.fetch = originalFetch; }
});


test("provider timeout aborts one attempt and becomes retryable HTTP 408", async () => {
  await assert.rejects(
    runWithProviderTimeout(10, new AbortController().signal, signal => new Promise((resolve, reject) => {
      signal.addEventListener("abort", () => reject(signal.reason), { once: true });
    })),
    error => isRetryableProviderError(error) && /408/.test(error.message)
  );
});

test("client cancellation is preserved and is not converted into a retryable timeout", async () => {
  const parent = new AbortController();
  const pending = runWithProviderTimeout(1000, parent.signal, signal => new Promise((resolve, reject) => {
    signal.addEventListener("abort", () => reject(Object.assign(new Error("cancelled"), { name: "AbortError" })), { once: true });
  }));
  parent.abort();
  await assert.rejects(pending, error => error.name === "AbortError" && !isRetryableProviderError(error));
});


test("provider circuit opens after three transient failures and recovers after cooldown", () => {
  resetProviderCircuitsForTests();
  const failure = new Error("Provider request failed (503): unavailable");
  recordProviderFailure("groq", failure, 1000);
  recordProviderFailure("groq", failure, 1100);
  assert.equal(providerCircuitStatus("groq", 1100).state, "closed");
  recordProviderFailure("groq", failure, 1200);
  assert.equal(providerCircuitStatus("groq", 1200).state, "open");
  assert.equal(providerCircuitAllowsAttempt("groq", 2000), false);
  assert.equal(providerCircuitStatus("groq", 31200).state, "half_open");
  assert.equal(providerCircuitAllowsAttempt("groq", 31200), true);
});

test("provider success resets circuit and non-retryable errors do not count", () => {
  resetProviderCircuitsForTests();
  recordProviderFailure("openai", new Error("Provider request failed (401): unauthorized"), 1000);
  assert.equal(providerCircuitStatus("openai", 1000).consecutiveFailures, 0);
  recordProviderFailure("openai", new Error("Provider request failed (503): unavailable"), 1100);
  recordProviderSuccess("openai", 1200);
  assert.equal(providerCircuitStatus("openai", 1200).state, "closed");
  assert.equal(providerCircuitStatus("openai", 1200).consecutiveFailures, 0);
});


test("only one concurrent half-open probe is admitted per process", () => {
  resetProviderCircuitsForTests();
  const failure = new Error("Provider request failed (503): unavailable");
  recordProviderFailure("groq", failure, 1000);
  recordProviderFailure("groq", failure, 1100);
  recordProviderFailure("groq", failure, 1200);
  assert.equal(acquireProviderAttempt("groq", 31200), true);
  assert.equal(acquireProviderAttempt("groq", 31200), false);
  recordProviderSuccess("groq", 31201);
  assert.equal(acquireProviderAttempt("groq", 31202), true);
});


test("persistent circuit adapter safely falls back to process memory without database config", async () => {
  const oldDatabase = process.env.DATABASE_URL;
  const oldPostgres = process.env.POSTGRES_URL;
  delete process.env.DATABASE_URL;
  delete process.env.POSTGRES_URL;
  resetProviderCircuitsForTests();
  try {
    const failure = new Error("Provider request failed (503): unavailable");
    recordProviderFailure("xai", failure, 1000);
    recordProviderFailure("xai", failure, 1100);
    recordProviderFailure("xai", failure, 1200);
    assert.equal(await acquirePersistentProviderAttempt("xai", new Date(2000)), false);
    const health = await persistentProviderHealth("xai");
    assert.equal(health.state, "open");
    assert.equal(health.consecutiveFailures, 3);
  } finally {
    if (oldDatabase === undefined) delete process.env.DATABASE_URL; else process.env.DATABASE_URL = oldDatabase;
    if (oldPostgres === undefined) delete process.env.POSTGRES_URL; else process.env.POSTGRES_URL = oldPostgres;
    resetProviderCircuitsForTests();
  }
});
