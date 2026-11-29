import test from "node:test";
import assert from "node:assert/strict";
import { validateSourceUrl, extractPageText, fetchResearchSource } from "./researchSources.js";

test("source URL validation rejects local, private, and non-HTTP destinations", () => {
  for (const url of ["file:///etc/passwd", "javascript:alert(1)", "http://localhost", "https://localhost.test",
    "http://127.0.0.1", "http://10.1.2.3", "http://192.168.1.1", "http://172.16.0.1",
    "http://169.254.169.254", "http://[::1]", "https://user:pass@example.com"]) {
    assert.throws(() => validateSourceUrl(url), /not permitted|invalid/i, url);
  }
  assert.equal(validateSourceUrl("https://example.com/path#section"), "https://example.com/path");
});

test("extractor strips scripts/styles/navigation markup and bounds text", () => {
  const text = extractPageText("<head><title>Hidden</title></head><script>bad()</script><style>x</style><nav>menu</nav><p>Hello&nbsp;world</p>");
  assert.equal(text, "Hello world");
  assert.ok(extractPageText("a".repeat(20_000)).length <= 12_000);
});

test("fetch source refuses redirect and unsupported content type", async () => {
  await assert.rejects(fetchResearchSource("https://example.com", {
    lookupImpl: async () => [{ address: "93.184.216.34", family: 4 }],
    fetchImpl: async (_url, options) => {
      assert.equal(options.redirect, "error");
      throw new Error("redirect");
    },
  }), { status: 502 });
  await assert.rejects(fetchResearchSource("https://example.com", {
    lookupImpl: async () => [{ address: "93.184.216.34", family: 4 }],
    fetchImpl: async () => ({ ok: true, headers: { get: () => "application/json" } }),
  }), { status: 415 });
});

test("fetch source returns bounded normalized metadata", async () => {
  const page = "<html><head><title>Example page</title></head><body><article><p>Useful content</p></article></body></html>";
  const result = await fetchResearchSource("https://example.com/article", {
    lookupImpl: async () => [{ address: "93.184.216.34", family: 4 }],
    fetchImpl: async (_url, options) => ({
      ok: true, headers: { get: (key) => key === "content-type" ? "text/html" : null },
      text: async () => page,
    }),
  });
  assert.equal(result.title, "Example page");
  assert.match(result.content, /Useful content/);
  assert.match(result.url, /example.com\/article/);
});

test("source fetch rejects private DNS answers before network request", async () => {
  let called = false;
  await assert.rejects(fetchResearchSource("https://example.com", {
    lookupImpl: async () => [{ address: "127.0.0.1", family: 4 }],
    fetchImpl: async () => { called = true; },
  }), { status: 400 });
  assert.equal(called, false);
});


test("source retrieval timeout also covers a stalled streamed response body", async () => {
  const started = Date.now();
  await assert.rejects(fetchResearchSource("https://example.com/article", {
    lookupImpl: async () => [{ address: "93.184.216.34", family: 4 }],
    fetchImpl: async (_url, options) => ({
      ok: true,
      headers: { get: (key) => key === "content-type" ? "text/html" : null },
      body: {
        getReader: () => ({
          read: () => new Promise((_, reject) => {
            options.signal.addEventListener("abort", () => {
              const error = new Error("reader aborted");
              error.name = "AbortError";
              reject(error);
            }, { once: true });
          }),
          cancel: async () => {},
          releaseLock: () => {},
        }),
      },
    }),
  }), { status: 504, message: "Source retrieval timed out" });
  assert.ok(Date.now() - started >= 7_000);
});


test("oversized source stream remains a size error if reader cancellation fails", async () => {
  let cancelled = false;
  await assert.rejects(fetchResearchSource("https://example.com/article", {
    lookupImpl: async () => [{ address: "93.184.216.34", family: 4 }],
    fetchImpl: async () => ({
      ok: true,
      headers: { get: (key) => key === "content-type" ? "text/html" : null },
      body: {
        getReader: () => ({
          read: async () => ({ done: false, value: new Uint8Array(256 * 1024 + 1) }),
          cancel: async () => { cancelled = true; throw new Error("stream already closed"); },
          releaseLock: () => {},
        }),
      },
    }),
  }), { status: 413, message: "Source page is too large" });
  assert.equal(cancelled, true);
});


test("source fetch accepts supported media types with charset and rejects lookalike types", async () => {
  const lookupImpl = async () => [{ address: "93.184.216.34", family: 4 }];
  const accepted = await fetchResearchSource("https://example.com", {
    lookupImpl,
    fetchImpl: async () => ({
      ok: true,
      headers: { get: () => "text/html; charset=utf-8" },
      text: async () => "<title>Safe</title><p>Content</p>",
    }),
  });
  assert.equal(accepted.title, "Safe");
  await assert.rejects(fetchResearchSource("https://example.com", {
    lookupImpl,
    fetchImpl: async () => ({
      ok: true,
      headers: { get: () => "text/html-malicious" },
      text: async () => "<p>not accepted</p>",
    }),
  }), { status: 415 });
});


test("source fetch accepts plain text and XHTML media types", async () => {
  for (const contentType of ["text/plain; charset=utf-8", "application/xhtml+xml"]) {
    const result = await fetchResearchSource("https://example.com", {
      lookupImpl: async () => [{ address: "93.184.216.34", family: 4 }],
      fetchImpl: async () => ({
        ok: true,
        headers: { get: () => contentType },
        text: async () => "<title>Supported</title><p>Content</p>",
      }),
    });
    assert.equal(result.title, "Supported");
  }
});


test("source fetch rejects mixed public and private DNS answers", async () => {
  let fetchCalled = false;
  await assert.rejects(fetchResearchSource("https://mixed.example", {
    lookupImpl: async () => [
      { address: "93.184.216.34", family: 4 },
      { address: "10.0.0.8", family: 4 },
    ],
    fetchImpl: async () => { fetchCalled = true; },
  }), { status: 400, message: "Source resolves to a restricted address" });
  assert.equal(fetchCalled, false);
});

test("source fetch rejects IPv6 loopback and IPv4-mapped IPv6 DNS answers", async () => {
  for (const address of ["::1", "::ffff:127.0.0.1"]) {
    let fetchCalled = false;
    await assert.rejects(fetchResearchSource("https://ipv6.example", {
      lookupImpl: async () => [{ address, family: 6 }],
      fetchImpl: async () => { fetchCalled = true; },
    }), { status: 400 });
    assert.equal(fetchCalled, false);
  }
});


test("source fetch rejects declared oversized content before reading body", async () => {
  let bodyRead = false;
  await assert.rejects(fetchResearchSource("https://example.com/large", {
    lookupImpl: async () => [{ address: "93.184.216.34", family: 4 }],
    fetchImpl: async () => ({
      ok: true,
      headers: { get: (key) => key === "content-type" ? "text/html" :
        key === "content-length" ? String(256 * 1024 + 1) : null },
      text: async () => { bodyRead = true; return "<p>large</p>"; },
    }),
  }), { status: 413, message: "Source page is too large" });
  assert.equal(bodyRead, false);
});

test("source fetch enforces byte limit on non-streamed bodies without content length", async () => {
  let bodyRead = false;
  await assert.rejects(fetchResearchSource("https://example.com/large", {
    lookupImpl: async () => [{ address: "93.184.216.34", family: 4 }],
    fetchImpl: async () => ({
      ok: true,
      headers: { get: (key) => key === "content-type" ? "text/html" : null },
      text: async () => {
        bodyRead = true;
        return "x".repeat(256 * 1024 + 1);
      },
    }),
  }), { status: 413, message: "Source page is too large" });
  assert.equal(bodyRead, true);
});


test("source retrieval timeout also covers a stalled buffered response body", async () => {
  const started = Date.now();
  await assert.rejects(fetchResearchSource("https://example.com/article", {
    lookupImpl: async () => [{ address: "93.184.216.34", family: 4 }],
    fetchImpl: async () => ({
      ok: true,
      headers: { get: (key) => key === "content-type" ? "text/html" : null },
      text: async () => new Promise(() => {}),
    }),
  }), { status: 504, message: "Source retrieval timed out" });
  assert.ok(Date.now() - started >= 7_000);
});


test("source fetch rejects additional non-global IPv4 DNS ranges", async () => {
  for (const address of ["198.51.100.10", "203.0.113.20", "192.88.99.1"]) {
    let fetchCalled = false;
    await assert.rejects(fetchResearchSource("https://reserved.example", {
      lookupImpl: async () => [{ address, family: 4 }],
      fetchImpl: async () => { fetchCalled = true; },
    }), { status: 400 });
    assert.equal(fetchCalled, false);
  }
});
