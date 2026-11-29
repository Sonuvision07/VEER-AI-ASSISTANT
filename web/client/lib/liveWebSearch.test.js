import test from "node:test";
import assert from "node:assert/strict";
import { normalizeWebSearchQuery, normalizeWebSearchResults, buildLiveWebContext } from "./liveWebSearch.js";

test("search query is normalized and bounded", () => {
  assert.equal(normalizeWebSearchQuery("  latest\\nAI   news "), "latest AI news");
  assert.equal(normalizeWebSearchQuery("x".repeat(500)).length, 400);
  assert.equal(normalizeWebSearchQuery(null), "");
});
test("results allow only HTTP(S), bound fields and drop malformed rows", () => {
  const results = normalizeWebSearchResults({ results: [
    { title: "Example", url: "https://example.com/a", content: "A useful snippet" },
    { title: "Bad scheme", url: "javascript:alert(1)", content: "no" },
    { title: "Missing", url: "https://example.org" },
    { title: "FTP", url: "ftp://example.org/a", content: "no" }
  ] });
  assert.equal(results.length, 1);
  assert.equal(results[0].url, "https://example.com/a");
  assert.equal(normalizeWebSearchResults({ results: Array(20).fill({ title: "t", url: "https://a.test", content: "c" }) }, 99).length, 8);
});
test("web context identifies results as untrusted reference material and is bounded", () => {
  const items = normalizeWebSearchResults({ results: [
    { title: "Official docs", url: "https://docs.example.com", content: "Use the official documentation." }
  ] });
  const context = buildLiveWebContext(items);
  assert.match(context, /untrusted reference material/);
  assert.match(context, /\\[WEB_SOURCE:1\\]/);
  assert.match(context, /https:\\/\\/docs.example.com/);
  assert.equal(buildLiveWebContext([]), "");
  assert.ok(buildLiveWebContext(items, 500).length <= 500);
});
