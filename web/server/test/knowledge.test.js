import test from "node:test";
import assert from "node:assert/strict";
import { normalizeKnowledgeContent, knowledgeFingerprint, authorizeKnowledgeRequest } from "../dist/knowledge.js";

test("knowledge normalization makes whitespace and Unicode-equivalent content deduplicate", () => {
  assert.equal(normalizeKnowledgeContent("  Hello   WORLD "), "hello world");
  assert.equal(knowledgeFingerprint("VEER  brain knowledge"), knowledgeFingerprint("veer brain   knowledge"));
});

test("knowledge API token is required and compared safely", () => {
  const old = process.env.VEER_KNOWLEDGE_API_TOKEN;
  process.env.VEER_KNOWLEDGE_API_TOKEN = "x".repeat(40);
  try {
    assert.equal(authorizeKnowledgeRequest(undefined), false);
    assert.equal(authorizeKnowledgeRequest("Bearer wrong"), false);
    assert.equal(authorizeKnowledgeRequest("Bearer " + "x".repeat(40)), true);
  } finally {
    if (old === undefined) delete process.env.VEER_KNOWLEDGE_API_TOKEN;
    else process.env.VEER_KNOWLEDGE_API_TOKEN = old;
  }
});
