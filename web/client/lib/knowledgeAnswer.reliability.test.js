import test from "node:test";
import assert from "node:assert/strict";
import { answerWithKnowledge } from "./knowledgeAnswer.js";

test("recovers from saved database failure by answering from live web evidence", async () => {
  let synthesizedSources;
  const result = await answerWithKnowledge("owner-1", "What is electrical isolation?", {
    retrieveKnowledge: async () => { throw new Error("database connection details must not leak"); },
    searchWeb: async () => ({
      provider: "test-search",
      results: [{
        title: "Electrical isolation guide",
        url: "https://example.com/isolation",
        snippet: "Isolate the supply and verify absence of voltage.",
      }],
    }),
    synthesizeResearch: async ({ sources }) => {
      synthesizedSources = sources;
      return {
        answer: "Verify the circuit is de-energized [S1].",
        citations: [sources[0]],
        provider: "test-ai",
        fallback_used: false,
      };
    },
  });

  assert.equal(result.saved_knowledge_used, false);
  assert.equal(result.saved_knowledge_count, 0);
  assert.equal(result.saved_knowledge_retrieval_failed, true);
  assert.equal(result.web_search_used, true);
  assert.equal(result.web_search_provider, "test-search");
  assert.equal(synthesizedSources.length, 1);
  assert.equal(result.citations[0].url, "https://example.com/isolation");
  assert.doesNotMatch(JSON.stringify(result), /database connection details/);
});

test("fails closed when saved knowledge is empty and live search returns no usable snippets", async () => {
  await assert.rejects(answerWithKnowledge("owner-1", "Question", {
    retrieveKnowledge: async () => [],
    searchWeb: async () => ({
      provider: "test-search",
      results: [
        { title: "No evidence", url: "https://example.com/empty", snippet: "   " },
        { title: "Malformed", url: "javascript:alert(1)", snippet: " " },
      ],
    }),
    synthesizeResearch: async () => {
      throw new Error("Synthesis must not run without evidence");
    },
  }), /No saved or web sources available/);
});

test("does not manufacture an answer when synthesis provider fails", async () => {
  await assert.rejects(answerWithKnowledge("owner-1", "Question", {
    retrieveKnowledge: async () => [{
      topic: "Grounded topic",
      summary: "Evidence summary",
      sources: [{ title: "Source", url: "https://example.com/source", snippet: "Evidence" }],
    }],
    liveSearch: false,
    synthesizeResearch: async () => {
      throw new Error("All configured research AI providers failed");
    },
  }), /All configured research AI providers failed/);
});

test("reports healthy empty saved store separately from retrieval failure", async () => {
  const result = await answerWithKnowledge("owner-1", "Question", {
    retrieveKnowledge: async () => [],
    searchWeb: async () => ({
      provider: "test-search",
      results: [{ title: "Web", url: "https://example.com/web", snippet: "Useful evidence" }],
    }),
    synthesizeResearch: async ({ sources }) => ({
      answer: "Web evidence [S1].",
      citations: [sources[0]],
      provider: "test-ai",
      fallback_used: false,
    }),
  });

  assert.equal(result.saved_knowledge_retrieval_failed, false);
  assert.equal(result.saved_knowledge_used, false);
  assert.equal(result.web_search_used, true);
});
