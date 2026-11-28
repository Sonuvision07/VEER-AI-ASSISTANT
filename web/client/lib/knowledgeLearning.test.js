import test from "node:test";
import assert from "node:assert/strict";
import { learnTopic } from "./knowledgeLearning.js";

const searchResult = {
  provider: "test-search",
  results: [{ title: "Source A", url: "https://example.com/a", snippet: "Snippet A", publishedAt: null, retrievedAt: "2026-11-28T00:00:00.000Z" }],
};

test("learns only after synthesis returns source citations and persists cited sources", async () => {
  let saved;
  const result = await learnTopic("owner-1", "AI safety", 30, {
    searchWeb: async () => searchResult,
    fetchResearchSource: async url => ({ url, title: "Fetched source A", content: "Verified source text", fetchedAt: "2026-11-28T00:00:00.000Z" }),
    synthesizeResearch: async ({ sources }) => ({
      answer: "A source-grounded summary [S1].",
      citations: [{ ...sources[0], id: "S1" }],
      sources,
      provider: "test-research",
      fallback_used: true,
    }),
    saveKnowledge: async (owner, record) => { saved = { owner, record }; return { knowledge_id: "saved-1" }; },
  });
  assert.equal(result.saved, true);
  assert.equal(result.provider, "test-research");
  assert.equal(result.search_provider, "test-search");
  assert.equal(result.fallback_used, true);
  assert.equal(result.citation_count, 1);
  assert.equal(saved.owner, "owner-1");
  assert.equal(saved.record.sources.length, 1);
  assert.equal(saved.record.sources[0].id, "S1");
});

test("does not persist if research synthesis has no valid citations", async () => {
  let persisted = false;
  await assert.rejects(learnTopic("owner-1", "AI safety", 30, {
    searchWeb: async () => searchResult,
    fetchResearchSource: async url => ({ url, title: "Fetched source A", content: "Evidence", fetchedAt: "2026-11-28T00:00:00.000Z" }),
    synthesizeResearch: async () => ({ answer: "Unsupported answer", citations: [], sources: [] }),
    saveKnowledge: async () => { persisted = true; },
  }), { status: 422 });
  assert.equal(persisted, false);
});

test("rejects invalid learning topic and review period before searching", async () => {
  let searched = false;
  const dependencies = { searchWeb: async () => { searched = true; } };
  await assert.rejects(learnTopic("owner-1", " ", 30, dependencies), /1 to 240/);
  await assert.rejects(learnTopic("owner-1", "Valid topic", 0, dependencies), /1 to 365/);
  assert.equal(searched, false);
});
