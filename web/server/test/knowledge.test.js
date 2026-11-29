import test from "node:test";
import assert from "node:assert/strict";
import { saveKnowledgeItem, searchKnowledge, validKnowledgeToken } from "../dist/knowledge.js";

test("knowledge saving rejects unsafe source protocols before database access", async () => {
  await assert.rejects(
    () => saveKnowledgeItem({ title: "A source", content: "This is sufficiently long source content for validation.", sourceUrl: "javascript:alert(1)", sourceName: "Test" }),
    /Invalid URL|Only HTTP/
  );
});

test("knowledge saving requires a meaningful title and source content", async () => {
  await assert.rejects(
    () => saveKnowledgeItem({ title: "x", content: "tiny", sourceUrl: "https://example.com", sourceName: "Example" }),
    /at least 20 characters/
  );
});

test("knowledge search rejects empty queries before database access", async () => {
  await assert.rejects(() => searchKnowledge(" "), /at least 2 characters/);
});

test("knowledge write authorization requires the configured bearer token", () => {
  const previous = process.env.VEER_CLOUD_API_TOKEN;
  try {
    process.env.VEER_CLOUD_API_TOKEN = "test-secret-token";
    assert.equal(validKnowledgeToken("Bearer test-secret-token"), true);
    assert.equal(validKnowledgeToken("Bearer wrong-token"), false);
    assert.equal(validKnowledgeToken(undefined), false);
    delete process.env.VEER_CLOUD_API_TOKEN;
    assert.equal(validKnowledgeToken("Bearer test-secret-token"), false);
  } finally {
    if (previous === undefined) delete process.env.VEER_CLOUD_API_TOKEN;
    else process.env.VEER_CLOUD_API_TOKEN = previous;
  }
});
