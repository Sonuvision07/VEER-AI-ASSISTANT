import test from "node:test";
import assert from "node:assert/strict";
import { synthesizeResearch, validateResearchInput } from "./researchSynthesis.js";
const source={title:"Example",url:"https://example.org",snippet:"A source snippet"};
test("validates source list and rejects malformed or excessive input",()=>{
 const v=validateResearchInput({query:"question",sources:[source]});
 assert.equal(v.sources[0].id,"S1");
 assert.throws(()=>validateResearchInput({query:"q",sources:[]}),{status:400});
 assert.throws(()=>validateResearchInput({query:"q",sources:[{...source,url:"javascript:bad"}]}),{status:400});
});
test("returns answer and only citations mapped to supplied source IDs",async()=>{
 const result=await synthesizeResearch({query:"q",sources:[source]},{
 env:{GEMINI_API_KEY:"secret"},
 fetchImpl:async(url,options)=>{assert.equal(options.redirect,"error");return {ok:true,text:async()=>JSON.stringify({candidates:[{content:{parts:[{text:"Fact [S1] and [S9]."}]}}]})};}
 });
 assert.equal(result.answer,"Fact [S1] and .");
 assert.deepEqual(result.citations.map(x=>x.id),["S1"]);
});
test("fails closed if key absent",async()=>{await assert.rejects(synthesizeResearch({query:"q",sources:[source]},{env:{}}),{status:503});});

test("falls back from Gemini to Groq and keeps only citations from supplied sources", async () => {
  const calls = [];
  const result = await synthesizeResearch({ query: "q", sources: [source] }, {
    env: { GEMINI_API_KEY: "gemini-secret", GROQ_API_KEY: "groq-secret" },
    fetchImpl: async (url, options) => {
      calls.push({ url, headers: options.headers, body: JSON.parse(options.body) });
      if (url.includes("generativelanguage.googleapis.com")) return { ok: false, status: 429 };
      return { ok: true, text: async () => JSON.stringify({
        choices: [{ message: { content: "Verified fact [S1] and unsupported [S2]." } }],
      }) };
    },
  });
  assert.equal(calls.length, 2);
  assert.equal(calls[0].url.includes("generativelanguage.googleapis.com"), true);
  assert.equal(calls[1].url, "https://api.groq.com/openai/v1/chat/completions");
  assert.equal(calls[1].headers.Authorization, "Bearer groq-secret");
  assert.equal(result.provider, "groq");
  assert.equal(result.fallback_used, true);
  assert.equal(result.answer, "Verified fact [S1] and unsupported .");
  assert.deepEqual(result.citations.map(item => item.id), ["S1"]);
});

test("uses OpenRouter when Gemini and Groq are not configured", async () => {
  let sent;
  const result = await synthesizeResearch({ query: "q", sources: [source] }, {
    env: { OPENROUTER_API_KEY: "openrouter-secret" },
    fetchImpl: async (url, options) => {
      sent = { url, headers: options.headers, body: JSON.parse(options.body) };
      return { ok: true, text: async () => JSON.stringify({
        choices: [{ message: { content: "Open answer [S1]." } }],
      }) };
    },
  });
  assert.equal(sent.url, "https://openrouter.ai/api/v1/chat/completions");
  assert.equal(sent.headers.Authorization, "Bearer openrouter-secret");
  assert.equal(sent.body.model, "openrouter/free");
  assert.equal(result.provider, "openrouter");
  assert.equal(result.fallback_used, false);
});

test("fails closed when every configured synthesis provider fails", async () => {
  await assert.rejects(synthesizeResearch({ query: "q", sources: [source] }, {
    env: { GEMINI_API_KEY: "gemini-secret", GROQ_API_KEY: "groq-secret" },
    fetchImpl: async () => ({ ok: false, status: 503 }),
  }), { status: 502 });
});


test("falls back when Gemini answers without valid citations", async () => {
  const calls = [];
  const result = await synthesizeResearch({ query: "q", sources: [source] }, {
    env: { GEMINI_API_KEY: "gemini-secret", GROQ_API_KEY: "groq-secret" },
    fetchImpl: async (url) => {
      calls.push(url);
      if (url.includes("generativelanguage.googleapis.com")) {
        return { ok: true, text: async () => JSON.stringify({
          candidates: [{ content: { parts: [{ text: "A plausible but uncited answer." }] } }],
        }) };
      }
      return { ok: true, text: async () => JSON.stringify({
        choices: [{ message: { content: "A source-supported answer [S1]." } }],
      }) };
    },
  });
  assert.equal(calls.length, 2);
  assert.equal(result.provider, "groq");
  assert.equal(result.fallback_used, true);
  assert.deepEqual(result.citations.map(item => item.id), ["S1"]);
});

test("rejects all uncited provider answers so knowledge is never persisted", async () => {
  let calls = 0;
  await assert.rejects(synthesizeResearch({ query: "q", sources: [source] }, {
    env: { GEMINI_API_KEY: "gemini-secret", GROQ_API_KEY: "groq-secret" },
    fetchImpl: async (url) => {
      calls += 1;
      if (url.includes("generativelanguage.googleapis.com")) {
        return { ok: true, text: async () => JSON.stringify({
          candidates: [{ content: { parts: [{ text: "Uncited answer." }] } }],
        }) };
      }
      return { ok: true, text: async () => JSON.stringify({
        choices: [{ message: { content: "Still no source reference." } }],
      }) };
    },
  }), { status: 422 });
  assert.equal(calls, 2);
});


test("provider connectivity probe returns the first working provider without exposing credentials", async () => {
  const result = await (await import("./researchSynthesis.js")).checkResearchProvider({
    env: { GEMINI_API_KEY: "private-gemini-key", GROQ_API_KEY: "private-groq-key" },
    fetchImpl: async (url) => {
      if (url.includes("generativelanguage.googleapis.com")) return { ok: false, status: 503 };
      return { ok: true, text: async () => JSON.stringify({
        choices: [{ message: { content: "VEER_PROVIDER_OK" } }],
      }) };
    },
  });
  assert.deepEqual(result, { ok: true, provider: "groq", fallback_used: true });
  assert.equal(JSON.stringify(result).includes("private-"), false);
});

test("provider connectivity probe fails safely when no provider is configured", async () => {
  await assert.rejects(
    (await import("./researchSynthesis.js")).checkResearchProvider({ env: {}, fetchImpl: async () => { throw new Error("must not call"); } }),
    { status: 503 },
  );
});


test("provider connectivity probe falls back when a provider ignores the exact probe instruction", async () => {
  const calls = [];
  const { checkResearchProvider } = await import("./researchSynthesis.js");
  const result = await checkResearchProvider({
    env: { GEMINI_API_KEY: "gemini-private", GROQ_API_KEY: "groq-private" },
    fetchImpl: async (url) => {
      calls.push(url);
      if (url.includes("generativelanguage.googleapis.com")) {
        return { ok: true, text: async () => JSON.stringify({
          candidates: [{ content: { parts: [{ text: "Here is a summary instead." }] } }],
        }) };
      }
      return { ok: true, text: async () => JSON.stringify({
        choices: [{ message: { content: "  VEER_PROVIDER_OK  " } }],
      }) };
    },
  });
  assert.equal(calls.length, 2);
  assert.deepEqual(result, { ok: true, provider: "groq", fallback_used: true });
});

test("provider connectivity probe rejects non-matching successful responses from every provider", async () => {
  const { checkResearchProvider } = await import("./researchSynthesis.js");
  await assert.rejects(checkResearchProvider({
    env: { GEMINI_API_KEY: "gemini-private" },
    fetchImpl: async () => ({
      ok: true,
      text: async () => JSON.stringify({
        candidates: [{ content: { parts: [{ text: "I am available." }] } }],
      }),
    }),
  }), { status: 502 });
});


test("provider connectivity probe preserves timeout status when all providers time out", async () => {
  const { checkResearchProvider } = await import("./researchSynthesis.js");
  await assert.rejects(checkResearchProvider({
    env: { GEMINI_API_KEY: "gemini-private", GROQ_API_KEY: "groq-private" },
    fetchImpl: async () => { const error = new Error("aborted"); error.name = "AbortError"; throw error; },
  }), { status: 504, message: "All configured research AI providers timed out" });
});


test("provider connectivity probe reports rate limiting only when every provider is rate limited", async () => {
  const { checkResearchProvider } = await import("./researchSynthesis.js");
  await assert.rejects(checkResearchProvider({
    env: { GEMINI_API_KEY: "gemini-private", GROQ_API_KEY: "groq-private" },
    fetchImpl: async () => ({ ok: false, status: 429 }),
  }), { status: 429, message: "All configured research AI providers are rate limited" });
});

test("provider connectivity probe reports generic failure when provider failures have mixed causes", async () => {
  const { checkResearchProvider } = await import("./researchSynthesis.js");
  let calls = 0;
  await assert.rejects(checkResearchProvider({
    env: { GEMINI_API_KEY: "gemini-private", GROQ_API_KEY: "groq-private" },
    fetchImpl: async () => {
      calls += 1;
      if (calls === 1) { const error = new Error("timeout"); error.name = "AbortError"; throw error; }
      return { ok: false, status: 401 };
    },
  }), { status: 502, message: "All configured research AI providers failed connectivity checks" });
  assert.equal(calls, 2);
});


test("research synthesis reports rate limiting only when every provider is rate limited", async () => {
  await assert.rejects(synthesizeResearch({ query: "q", sources: [source] }, {
    env: { GEMINI_API_KEY: "gemini-secret", GROQ_API_KEY: "groq-secret" },
    fetchImpl: async () => ({ ok: false, status: 429 }),
  }), { status: 429, message: "All configured research AI providers are rate limited" });
});

test("research synthesis reports timeout only when every provider times out", async () => {
  await assert.rejects(synthesizeResearch({ query: "q", sources: [source] }, {
    env: { GEMINI_API_KEY: "gemini-secret", GROQ_API_KEY: "groq-secret" },
    fetchImpl: async () => { const error = new Error("aborted"); error.name = "AbortError"; throw error; },
  }), { status: 504, message: "All configured research AI providers timed out" });
});

test("research synthesis uses generic failure for mixed provider failure causes", async () => {
  let calls = 0;
  await assert.rejects(synthesizeResearch({ query: "q", sources: [source] }, {
    env: { GEMINI_API_KEY: "gemini-secret", GROQ_API_KEY: "groq-secret" },
    fetchImpl: async () => {
      calls += 1;
      if (calls === 1) return { ok: false, status: 429 };
      return { ok: false, status: 401 };
    },
  }), { status: 502, message: "All configured research AI providers failed" });
  assert.equal(calls, 2);
});


test("provider request timeout also covers a stalled response body", async () => {
  const started = Date.now();
  await assert.rejects(synthesizeResearch({ query: "q", sources: [source] }, {
    env: { GEMINI_API_KEY: "gemini-secret" },
    fetchImpl: async (_url, options) => ({
      ok: true,
      body: {
        getReader: () => ({
          read: () => new Promise((_, reject) => {
            options.signal.addEventListener("abort", () => {
              const error = new Error("body read aborted");
              error.name = "AbortError";
              reject(error);
            }, { once: true });
          }),
          releaseLock: () => {},
        }),
      },
    }),
  }), { status: 504, message: "All configured research AI providers timed out" });
  assert.ok(Date.now() - started >= 9_000);
});


test("falls back when a provider returns malformed JSON", async () => {
  const calls = [];
  const result = await synthesizeResearch({ query: "q", sources: [source] }, {
    env: { GEMINI_API_KEY: "gemini-secret", GROQ_API_KEY: "groq-secret" },
    fetchImpl: async (url) => {
      calls.push(url);
      if (url.includes("generativelanguage.googleapis.com")) {
        return { ok: true, text: async () => "{not valid JSON" };
      }
      return { ok: true, text: async () => JSON.stringify({
        choices: [{ message: { content: "Recovered answer [S1]." } }],
      }) };
    },
  });
  assert.equal(calls.length, 2);
  assert.equal(result.provider, "groq");
  assert.equal(result.fallback_used, true);
  assert.equal(result.answer, "Recovered answer [S1].");
});

test("rejects oversized streamed provider responses and cancels the reader", async () => {
  let cancelled = false;
  await assert.rejects(synthesizeResearch({ query: "q", sources: [source] }, {
    env: { GEMINI_API_KEY: "gemini-secret" },
    fetchImpl: async () => ({
      ok: true,
      body: {
        getReader: () => ({
          read: async () => ({ done: false, value: new Uint8Array(128 * 1024 + 1) }),
          cancel: async () => { cancelled = true; },
          releaseLock: () => {},
        }),
      },
    }),
  }), { status: 502, message: "All configured research AI providers failed" });
  assert.equal(cancelled, true);
});


test("input validation rejects credential-bearing URLs and unsupported protocols", () => {
  assert.throws(() => validateResearchInput({ query: "q", sources: [{
    ...source, url: "https://user:pass@example.org/path",
  }] }), { status: 400 });
  assert.throws(() => validateResearchInput({ query: "q", sources: [{
    ...source, url: "ftp://example.org/file",
  }] }), { status: 400 });
});

test("input validation bounds source title and snippet lengths", () => {
  const validated = validateResearchInput({ query: "q", sources: [{
    title: "T".repeat(500), url: "https://example.org", snippet: "S".repeat(4000),
  }] });
  assert.equal(validated.sources[0].title.length, 300);
  assert.equal(validated.sources[0].snippet.length, 1800);
  assert.equal(validated.sources[0].url, "https://example.org/");
});


test("rejects oversized declared provider content length before reading the body", async () => {
  let bodyRead = false;
  await assert.rejects(synthesizeResearch({ query: "q", sources: [source] }, {
    env: { GEMINI_API_KEY: "gemini-secret" },
    fetchImpl: async () => ({
      ok: true,
      headers: { get: (name) => name.toLowerCase() === "content-length" ? String(128 * 1024 + 1) : null },
      text: async () => { bodyRead = true; return "{}"; },
    }),
  }), { status: 502, message: "All configured research AI providers failed" });
  assert.equal(bodyRead, false);
});

test("rejects oversized non-streamed provider response bodies", async () => {
  let bodyRead = false;
  await assert.rejects(synthesizeResearch({ query: "q", sources: [source] }, {
    env: { GEMINI_API_KEY: "gemini-secret" },
    fetchImpl: async () => ({
      ok: true,
      headers: { get: () => null },
      text: async () => { bodyRead = true; return "x".repeat(128 * 1024 + 1); },
    }),
  }), { status: 502, message: "All configured research AI providers failed" });
  assert.equal(bodyRead, true);
});


test("oversized streamed provider response remains a size error if reader cancellation fails", async () => {
  let cancelled = false;
  await assert.rejects(synthesizeResearch({ query: "q", sources: [source] }, {
    env: { GEMINI_API_KEY: "gemini-secret" },
    fetchImpl: async () => ({
      ok: true,
      body: {
        getReader: () => ({
          read: async () => ({ done: false, value: new Uint8Array(128 * 1024 + 1) }),
          cancel: async () => { cancelled = true; throw new Error("stream already closed"); },
          releaseLock: () => {},
        }),
      },
    }),
  }), { status: 502, message: "All configured research AI providers failed" });
  assert.equal(cancelled, true);
});
