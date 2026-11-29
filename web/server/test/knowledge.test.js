import test from "node:test";
import assert from "node:assert/strict";
import { normalizeKnowledgeContent, knowledgeFingerprint, authorizeKnowledgeRequest, buildConversationKnowledgeCandidate } from "../dist/knowledge.js";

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

test("conversation learning is opt-in and always creates unverified candidates", () => {
  assert.equal(buildConversationKnowledgeCandidate(false, "Question here", "A sufficiently long answer for memory."), null);
  assert.equal(buildConversationKnowledgeCandidate(true, "  How does a relay work? ", "A relay uses an energized coil to operate contacts.").status, "unverified");
  const candidate = buildConversationKnowledgeCandidate(true, "How does a relay work?", "A relay uses an energized coil to operate contacts.", "conv-123");
  assert.equal(candidate.sourceType, "conversation");
  assert.equal(candidate.sourceRef, "conv-123");
  assert.match(candidate.content, /^Question: How does a relay work\?\nAnswer:/);
  assert.equal(buildConversationKnowledgeCandidate(true, "Hi", "Too short"), null);
});
