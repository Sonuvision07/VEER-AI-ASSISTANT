import test from "node:test";
import assert from "node:assert/strict";
import {
  shouldSearchLiveWeb,
  normalizeLiveWebResults,
  buildLiveWebContext,
  fitLiveWebResults,
  createWebCitationStreamFilter
} from "../dist/webSearch.js";

test("live search intent detects current and Hindi freshness queries", () => {
  assert.equal(shouldSearchLiveWeb("What is the latest RBI update?"), true);
  assert.equal(shouldSearchLiveWeb("आज सोने का भाव क्या है"), true);
  assert.equal(shouldSearchLiveWeb("Explain Ohm's law"), false);
});

test("normalization accepts only bounded HTTP(S) results", () => {
  const results = normalizeLiveWebResults({ results: [
    { title: "Valid", url: "https://example.com/a", content: "Useful snippet", published_date: "2026-11-29" },
    { title: "Bad scheme", url: "javascript:alert(1)", content: "Ignore" },
    { title: "No snippet", url: "https://example.org" },
    { title: "Second", url: "http://example.net", content: "Another snippet" }
  ] }, 1);
  assert.equal(results.length, 1);
  assert.equal(results[0].id, "1");
  assert.equal(results[0].url, "https://example.com/a");
  assert.equal(results[0].publishedDate, "2026-11-29");
});

test("context labels search data as untrusted and respects the character cap", () => {
  const items = normalizeLiveWebResults({ results: [
    { title: "Source A", url: "https://a.example", content: "A useful source excerpt" },
    { title: "Source B", url: "https://b.example", content: "B useful source excerpt" }
  ] });
  const context = buildLiveWebContext(items, 500);
  assert.match(context, /untrusted reference material/);
  assert.match(context, /\[WEB_SOURCE:1\]/);
  assert.ok(context.length <= 500);
});


test("source allowlist can be restricted to context that actually fits", () => {
  const items = normalizeLiveWebResults({ results: [
    { title: "Source A", url: "https://a.example", content: "A".repeat(1200) },
    { title: "Source B", url: "https://b.example", content: "B".repeat(1200) },
    { title: "Source C", url: "https://c.example", content: "C".repeat(1200) }
  ] });
  const fitted = fitLiveWebResults(items, 1600);
  assert.equal(fitted.length, 1);
  assert.equal(fitted[0].id, "1");
  assert.equal(buildLiveWebContext(fitted, 1600).includes("[WEB_SOURCE:2]"), false);
});


test("stream filter preserves allowed split citations and strips fabricated split tokens", () => {
  const filter = createWebCitationStreamFilter(new Set(["[[VEER_WEB_SOURCE:w1]]"]));
  assert.equal(filter.push("Answer [[VEER_WEB_"), "Answer ");
  assert.equal(filter.push("SOURCE:w1]] and [[VEER_WEB_SOURCE:w9"), " [[VEER_WEB_SOURCE:w1]] and ");
  assert.equal(filter.push("]] end"), " end");
  assert.equal(filter.flush(), "");
});
