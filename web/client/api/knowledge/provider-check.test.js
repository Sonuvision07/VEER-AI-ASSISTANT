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


test("provider check returns sanitized live provider status after authentication", async () => {
  const previous = {
    token: process.env.VEER_CLOUD_API_TOKEN,
    gemini: process.env.GEMINI_API_KEY,
    groq: process.env.GROQ_API_KEY,
    openrouter: process.env.OPENROUTER_API_KEY,
    fetch: globalThis.fetch,
  };
  process.env.VEER_CLOUD_API_TOKEN = "v".repeat(40);
  process.env.GEMINI_API_KEY = "gemini-private-test-key";
  delete process.env.GROQ_API_KEY;
  delete process.env.OPENROUTER_API_KEY;
  globalThis.fetch = async (url, options) => {
    assert.match(String(url), /generativelanguage\.googleapis\.com/);
    assert.equal(options.redirect, "error");
    return {
      ok: true,
      headers: { get: () => null },
      text: async () => JSON.stringify({
        candidates: [{ content: { parts: [{ text: "VEER_PROVIDER_OK" }] } }],
      }),
    };
  };
  const res = createResponse();
  try {
    await handler({
      method: "POST",
      headers: { authorization: "Bearer " + "v".repeat(40) },
    }, res);
    assert.equal(res.statusCode, 200);
    const payload = JSON.parse(res.body);
    assert.deepEqual(payload, { ok: true, provider: "gemini", fallback_used: false });
    assert.equal(JSON.stringify(payload).includes("private"), false);
  } finally {
    if (previous.token === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous.token;
    if (previous.gemini === undefined) delete process.env.GEMINI_API_KEY;
    else process.env.GEMINI_API_KEY = previous.gemini;
    if (previous.groq === undefined) delete process.env.GROQ_API_KEY;
    else process.env.GROQ_API_KEY = previous.groq;
    if (previous.openrouter === undefined) delete process.env.OPENROUTER_API_KEY;
    else process.env.OPENROUTER_API_KEY = previous.openrouter;
    globalThis.fetch = previous.fetch;
  }
});


test("provider check returns a generic failure without exposing provider credentials or upstream details", async () => {
  const previous = {
    token: process.env.VEER_CLOUD_API_TOKEN,
    gemini: process.env.GEMINI_API_KEY,
    groq: process.env.GROQ_API_KEY,
    openrouter: process.env.OPENROUTER_API_KEY,
    fetch: globalThis.fetch,
  };
  process.env.VEER_CLOUD_API_TOKEN = "v".repeat(40);
  process.env.GEMINI_API_KEY = "gemini-private-test-key";
  delete process.env.GROQ_API_KEY;
  delete process.env.OPENROUTER_API_KEY;
  globalThis.fetch = async () => ({ ok: false, status: 401 });
  const res = createResponse();
  try {
    await handler({
      method: "POST",
      headers: { authorization: "Bearer " + "v".repeat(40) },
    }, res);
    assert.equal(res.statusCode, 502);
    const payload = JSON.parse(res.body);
    assert.equal(payload.ok, false);
    assert.match(payload.error, /no configured ai provider passed/i);
    assert.equal(JSON.stringify(payload).includes("gemini-private"), false);
    assert.equal(JSON.stringify(payload).includes("401"), false);
  } finally {
    if (previous.token === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous.token;
    if (previous.gemini === undefined) delete process.env.GEMINI_API_KEY;
    else process.env.GEMINI_API_KEY = previous.gemini;
    if (previous.groq === undefined) delete process.env.GROQ_API_KEY;
    else process.env.GROQ_API_KEY = previous.groq;
    if (previous.openrouter === undefined) delete process.env.OPENROUTER_API_KEY;
    else process.env.OPENROUTER_API_KEY = previous.openrouter;
    globalThis.fetch = previous.fetch;
  }
});


test("provider check preserves timeout status while returning a sanitized message", async () => {
  const previous = {
    token: process.env.VEER_CLOUD_API_TOKEN,
    gemini: process.env.GEMINI_API_KEY,
    groq: process.env.GROQ_API_KEY,
    openrouter: process.env.OPENROUTER_API_KEY,
    fetch: globalThis.fetch,
  };
  process.env.VEER_CLOUD_API_TOKEN = "v".repeat(40);
  process.env.GEMINI_API_KEY = "gemini-private-test-key";
  delete process.env.GROQ_API_KEY;
  delete process.env.OPENROUTER_API_KEY;
  globalThis.fetch = async () => {
    const error = new Error("upstream timeout with private details");
    error.name = "AbortError";
    throw error;
  };
  const res = createResponse();
  try {
    await handler({
      method: "POST",
      headers: { authorization: "Bearer " + "v".repeat(40) },
    }, res);
    assert.equal(res.statusCode, 504);
    const payload = JSON.parse(res.body);
    assert.equal(payload.ok, false);
    assert.match(payload.error, /no configured ai provider passed/i);
    assert.equal(JSON.stringify(payload).includes("private"), false);
    assert.equal(JSON.stringify(payload).includes("upstream timeout"), false);
  } finally {
    if (previous.token === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous.token;
    if (previous.gemini === undefined) delete process.env.GEMINI_API_KEY;
    else process.env.GEMINI_API_KEY = previous.gemini;
    if (previous.groq === undefined) delete process.env.GROQ_API_KEY;
    else process.env.GROQ_API_KEY = previous.groq;
    if (previous.openrouter === undefined) delete process.env.OPENROUTER_API_KEY;
    else process.env.OPENROUTER_API_KEY = previous.openrouter;
    globalThis.fetch = previous.fetch;
  }
});


test("provider check preserves rate-limit status without exposing credentials or upstream details", async () => {
  const previous = {
    token: process.env.VEER_CLOUD_API_TOKEN,
    gemini: process.env.GEMINI_API_KEY,
    groq: process.env.GROQ_API_KEY,
    openrouter: process.env.OPENROUTER_API_KEY,
    fetch: globalThis.fetch,
  };
  process.env.VEER_CLOUD_API_TOKEN = "v".repeat(40);
  process.env.GEMINI_API_KEY = "gemini-private-test-key";
  process.env.GROQ_API_KEY = "groq-private-test-key";
  delete process.env.OPENROUTER_API_KEY;
  globalThis.fetch = async () => ({ ok: false, status: 429 });
  const res = createResponse();
  try {
    await handler({
      method: "POST",
      headers: { authorization: "Bearer " + "v".repeat(40) },
    }, res);
    assert.equal(res.statusCode, 429);
    const payload = JSON.parse(res.body);
    assert.equal(payload.ok, false);
    assert.match(payload.error, /no configured ai provider passed/i);
    assert.equal(JSON.stringify(payload).includes("private-test-key"), false);
    assert.equal(JSON.stringify(payload).includes("quota"), false);
  } finally {
    if (previous.token === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous.token;
    if (previous.gemini === undefined) delete process.env.GEMINI_API_KEY;
    else process.env.GEMINI_API_KEY = previous.gemini;
    if (previous.groq === undefined) delete process.env.GROQ_API_KEY;
    else process.env.GROQ_API_KEY = previous.groq;
    if (previous.openrouter === undefined) delete process.env.OPENROUTER_API_KEY;
    else process.env.OPENROUTER_API_KEY = previous.openrouter;
    globalThis.fetch = previous.fetch;
  }
});


test("invalid bearer token never triggers an external AI provider request", async () => {
  const previous = {
    token: process.env.VEER_CLOUD_API_TOKEN,
    gemini: process.env.GEMINI_API_KEY,
    fetch: globalThis.fetch,
  };
  process.env.VEER_CLOUD_API_TOKEN = "expected-token-value-".padEnd(40, "x");
  process.env.GEMINI_API_KEY = "private-provider-key";
  let fetchCalls = 0;
  globalThis.fetch = async () => {
    fetchCalls += 1;
    throw new Error("Provider must not be called for unauthorized requests");
  };
  const res = createResponse();
  try {
    await handler({
      method: "POST",
      headers: { authorization: "Bearer wrong-token-value-".padEnd(40, "x") },
    }, res);
    assert.equal(res.statusCode, 401);
    assert.equal(fetchCalls, 0);
    assert.equal(JSON.parse(res.body).ok, false);
  } finally {
    if (previous.token === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous.token;
    if (previous.gemini === undefined) delete process.env.GEMINI_API_KEY;
    else process.env.GEMINI_API_KEY = previous.gemini;
    globalThis.fetch = previous.fetch;
  }
});
