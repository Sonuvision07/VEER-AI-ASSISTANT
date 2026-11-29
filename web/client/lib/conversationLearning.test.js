import test from "node:test";
import assert from "node:assert/strict";
import { buildConversationKnowledgeCandidate, persistConversationKnowledge } from "./conversationLearning.js";

test("conversation memory is disabled unless explicitly opted in", () => {
  assert.equal(buildConversationKnowledgeCandidate(false, "Question", "A long enough answer for memory."), null);
  assert.equal(buildConversationKnowledgeCandidate(undefined, "Question", "A long enough answer for memory."), null);
});

test("opted-in candidate is bounded and always unverified", () => {
  const item = buildConversationKnowledgeCandidate(true, "  How does a relay work? ", "A relay uses an energized coil to operate contacts.", "chat-123");
  assert.equal(item.title, "How does a relay work?");
  assert.equal(item.sourceType, "conversation");
  assert.equal(item.sourceRef, "chat-123");
  assert.deepEqual(item.tags, ["conversation", "needs-review"]);
  assert.equal(item.status, "unverified");
  assert.match(item.content, /^Question: How does a relay work\?\nAnswer:/);
  assert.equal(item.fingerprint.length, 64);
});

test("short or invalid conversation content is not saved", () => {
  assert.equal(buildConversationKnowledgeCandidate(true, "x", "An answer long enough."), null);
  assert.equal(buildConversationKnowledgeCandidate(true, "A valid question", "tiny"), null);
  assert.equal(buildConversationKnowledgeCandidate(true, "", "An answer long enough."), null);
});

test("persistence uses the owner-scoped knowledge table and returns inserted row", async () => {
  const candidate = buildConversationKnowledgeCandidate(true, "Why use a relay?", "A relay lets a low-power control signal switch another circuit.");
  let captured;
  const sql = async (strings, ...values) => {
    captured = { query: strings.join("?"), values };
    return [{ id: 42, title: candidate.title, status: "unverified" }];
  };
  const result = await persistConversationKnowledge(sql, "owner-1", candidate);
  assert.equal(result.id, 42);
  assert.match(captured.query, /INSERT INTO veer_knowledge/);
  assert.match(captured.query, /IN \('verified','rejected'\)/);
  assert.ok(captured.values.includes("owner-1"));
  assert.ok(captured.values.includes(candidate.fingerprint));
});
