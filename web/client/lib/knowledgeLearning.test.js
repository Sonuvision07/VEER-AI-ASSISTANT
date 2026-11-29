import test from "node:test";
import assert from "node:assert/strict";
import { learnTopic } from "./knowledgeLearning.js";

const searchResult = {
  provider: "test-search",
  results: [{ title: "Source A", url: "https://example.com/a", snippet: "Snippet A", publishedAt: null, retrievedAt: "2026-11-28T00:00:00.000Z" }],
};

test("learns from bounded search snippets only after synthesis returns source citations", async () => {
  let saved;
  let fetched = false;
  const result = await learnTopic("owner-1", "AI safety", 30, {
    searchWeb: async () => searchResult,
    fetchResearchSource: async () => { fetched = true; throw new Error("must not fetch result URLs"); },
    synthesizeResearch: async ({ sources }) => ({
      answer: "A source-grounded summary [S1].",
      citations: [{ ...sources[0], id: "S1" }],
      sources,
      provider: "test-research",
      fallback_used: true,
    }),
    saveKnowledge: async (owner, record) => { saved = { owner, record }; return { knowledge_id: "saved-1" }; },
  });
  assert.equal(fetched, false);
  assert.equal(result.saved, true);
  assert.equal(result.provider, "test-research");
  assert.equal(result.search_provider, "test-search");
  assert.equal(result.fallback_used, true);
  assert.equal(result.citation_count, 1);
  assert.equal(saved.owner, "owner-1");
  assert.equal(saved.record.sources.length, 1);
  assert.equal(saved.record.sources[0].id, "S1");
  assert.equal(saved.record.sources[0].snippet, "Snippet A");
});

test("does not fetch even a loopback result URL and does not persist without citations", async () => {
  let fetched = false;
  let persisted = false;
  await assert.rejects(learnTopic("owner-1", "AI safety", 30, {
    searchWeb: async () => ({ provider: "test", results: [{ title: "Local", url: "http://127.0.0.1/admin", snippet: "Untrusted snippet" }] }),
    fetchResearchSource: async () => { fetched = true; },
    synthesizeResearch: async () => ({ answer: "Unsupported answer", citations: [], sources: [] }),
    saveKnowledge: async () => { persisted = true; },
  }), { status: 422 });
  assert.equal(fetched, false);
  assert.equal(persisted, false);
});

test("rejects empty snippets and does not persist", async () => {
  let persisted = false;
  await assert.rejects(learnTopic("owner-1", "AI safety", 30, {
    searchWeb: async () => ({ provider: "test", results: [{ title: "Empty", url: "https://example.com", snippet: "  " }] }),
    synthesizeResearch: async () => { throw new Error("should not synthesize"); },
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
