import test from "node:test";
import assert from "node:assert/strict";
import { answerWithKnowledge } from "./knowledgeAnswer.js";
import { retrieveKnowledge } from "./knowledgeStore.js";

test("saved-knowledge answer retrieval is owner-isolated and preserves source citations end to end", async () => {
  const sqlCalls = [];
  const rowsByOwner = {
    "owner-alpha": [{
      knowledge_id: "alpha-note",
      topic: "Electrical safety",
      summary: "Isolate power and verify zero voltage before maintenance.",
      sources: [{
        title: "Electrical safety guide",
        url: "https://example.com/electrical-safety",
        snippet: "Verify isolation before work.",
      }],
    }],
    "owner-beta": [{
      knowledge_id: "beta-note",
      topic: "Private finance",
      summary: "This note belongs only to owner beta.",
      sources: [{
        title: "Private finance note",
        url: "https://example.com/private-finance",
        snippet: "Owner beta only.",
      }],
    }],
  };

  const sql = async (strings, ...params) => {
    const statement = strings.join("?");
    if (/^\s*SELECT/i.test(statement)) {
      sqlCalls.push({ statement, params });
      const owner = params[1];
      const query = params[0];
      assert.equal(params[2], query, "the normalized search query is used consistently");
      assert.equal(params[3], 3, "answer retrieval stays bounded to three notes");
      return rowsByOwner[owner] || [];
    }
    return [];
  };

  const answerFor = (owner) => answerWithKnowledge(owner, "electrical safety", {
    retrieveKnowledge: (authenticatedOwner, query, options) =>
      retrieveKnowledge(authenticatedOwner, query, { ...options, sql }),
    liveSearch: false,
    synthesizeResearch: async ({ sources }) => ({
      answer: "Follow the cited safety procedure [S1].",
      citations: [sources[0]],
      provider: "integration-test",
      fallback_used: false,
    }),
  });

  const alpha = await answerFor("owner-alpha");
  assert.equal(alpha.saved_knowledge_used, true);
  assert.equal(alpha.saved_knowledge_count, 1);
  assert.equal(alpha.web_search_used, false);
  assert.equal(alpha.citations.length, 1);
  assert.equal(alpha.citations[0].url, "https://example.com/electrical-safety");
  assert.match(alpha.answer, /\[S1\]/);

  const beta = await answerFor("owner-beta");
  assert.equal(beta.saved_knowledge_used, true);
  assert.equal(beta.citations.length, 1);
  assert.equal(beta.citations[0].url, "https://example.com/private-finance");
  assert.notEqual(beta.citations[0].url, alpha.citations[0].url);

  await assert.rejects(answerFor("owner-gamma"), /No saved or web sources available/);

  assert.equal(sqlCalls.length, 3);
  assert.deepEqual(sqlCalls.map(call => call.params[1]), ["owner-alpha", "owner-beta", "owner-gamma"]);
  for (const call of sqlCalls) {
    assert.match(call.statement, /WHERE owner = \?/);
  }
});
