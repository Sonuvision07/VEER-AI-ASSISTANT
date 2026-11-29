import test from "node:test";
import assert from "node:assert/strict";
import { isSafeKnowledgeSourceUrl } from "./knowledgeSourceUrl.js";

test("accepts valid HTTP and HTTPS source URLs", () => {
  assert.equal(isSafeKnowledgeSourceUrl("https://example.com/article"), true);
  assert.equal(isSafeKnowledgeSourceUrl("http://example.com/article"), true);
});

test("rejects unsafe schemes, credentials, and malformed URLs", () => {
  for (const value of [
    "javascript:alert(1)",
    "data:text/html,hello",
    "file:///etc/passwd",
    "https://user:pass@example.com/private",
    "https://@example.com/",
    "not a url",
    "",
    null,
    42,
  ]) {
    assert.equal(isSafeKnowledgeSourceUrl(value), false, String(value));
  }
});

test("rejects HTTP-like strings without a real hostname", () => {
  assert.equal(isSafeKnowledgeSourceUrl("https://"), false);
  assert.equal(isSafeKnowledgeSourceUrl("https:///path"), false);
});
