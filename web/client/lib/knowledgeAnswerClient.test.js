import test from "node:test";
import assert from "node:assert/strict";
import { requestKnowledgeAnswer, KnowledgeAnswerClientError } from "./knowledgeAnswerClient.js";

test("sends an authenticated no-store answer request", async () => {
  let captured;
  const payload = { ok: true, answer: "Grounded answer", citations: [{ id: "S1" }] };
  const result = await requestKnowledgeAnswer("  What is VEER? ", "x".repeat(40), {
    fetchImpl: async (url, options) => {
      captured = { url, options };
      return { ok: true, status: 200, json: async () => payload };
    },
  });
  assert.equal(result.answer, "Grounded answer");
  assert.equal(captured.url, "/api/knowledge/answer");
  assert.equal(captured.options.headers.Authorization, "Bearer " + "x".repeat(40));
  assert.equal(captured.options.cache, "no-store");
  assert.deepEqual(JSON.parse(captured.options.body), { query: "What is VEER?" });
});

test("rejects invalid questions and missing credentials before network access", async () => {
  let called = false;
  const fetchImpl = async () => { called = true; throw new Error("unexpected fetch"); };
  await assert.rejects(requestKnowledgeAnswer(" ", "x".repeat(40), { fetchImpl }), KnowledgeAnswerClientError);
  await assert.rejects(requestKnowledgeAnswer("hello", "short", { fetchImpl }), e => e instanceof KnowledgeAnswerClientError && e.status === 401);
  assert.equal(called, false);
});

test("surfaces safe API errors", async () => {
  await assert.rejects(
    requestKnowledgeAnswer("hello", "x".repeat(40), {
      fetchImpl: async () => ({ ok: false, status: 401, json: async () => ({ ok: false, error: "Valid cloud bearer authentication required" }) }),
    }),
    e => e instanceof KnowledgeAnswerClientError && e.status === 401 && /bearer/.test(e.message),
  );
});
