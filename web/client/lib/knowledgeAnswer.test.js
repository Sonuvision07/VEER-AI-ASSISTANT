import test from "node:test";
import assert from "node:assert/strict";
import { answerWithKnowledge } from "./knowledgeAnswer.js";

test("combines retrieved saved knowledge and web sources into a cited answer", async () => {
  let input;
  const result = await answerWithKnowledge("owner-1", "How does VEER learn?", {
    retrieveKnowledge: async () => [{
      topic: "Learning",
      summary: "VEER stores source-grounded notes.",
      sources: [{ title: "Guide", url: "https://example.com/guide", snippet: "Saved source excerpt" }],
    }],
    searchWeb: async () => ({ provider: "test-search", results: [{ title: "Web", url: "https://example.com/web", snippet: "Web excerpt" }] }),
    synthesizeResearch: async body => {
      input = body;
      return { answer: "Combined answer [S1] [S2].", citations: body.sources.slice(0, 2), provider: "test-ai", fallback_used: false };
    },
  });
  assert.equal(input.sources.length, 2);
  assert.equal(input.sources[1].snippet, "Web excerpt");
  assert.match(input.sources[0].title, /VEER saved/);
  assert.equal(result.saved_knowledge_used, true);
  assert.equal(result.web_search_used, true);
  assert.equal(result.provider, "test-ai");
  assert.match(result.answer, /Combined answer/);
});

test("can answer from saved notes if live search fails", async () => {
  const result = await answerWithKnowledge("owner-1", "Question", {
    retrieveKnowledge: async () => [{ topic: "T", summary: "Note", sources: [{ title: "A", url: "https://example.com", snippet: "Text" }] }],
    searchWeb: async () => { throw new Error("search down"); },
    synthesizeResearch: async ({ sources }) => ({ answer: "Answer [S1]", citations: [sources[0]], provider: "mock", fallback_used: false }),
  });
  assert.equal(result.saved_knowledge_used, true);
  assert.equal(result.web_search_used, false);
});

test("rejects invalid question before calling dependencies", async () => {
  await assert.rejects(answerWithKnowledge("owner-1", " ", {}), /1 to 500/);
});

test("does not fetch arbitrary web result URLs in the answer path", async () => {
  let fetchAttempted = false;
  let received;
  await answerWithKnowledge("owner-1", "Question", {
    retrieveKnowledge: async () => [],
    searchWeb: async () => ({ provider: "test-search", results: [
      { title: "Result", url: "http://127.0.0.1/admin", snippet: "Search snippet" },
    ] }),
    fetchResearchSource: async () => { fetchAttempted = true; throw new Error("must not fetch"); },
    synthesizeResearch: async ({ sources }) => {
      received = sources;
      return { answer: "Evidence [S1]", citations: [sources[0]], provider: "mock", fallback_used: false };
    },
  });
  assert.equal(fetchAttempted, false);
  assert.equal(received[0].snippet, "Search snippet");
});


test("passes the authenticated owner unchanged to private knowledge retrieval", async () => {
  let receivedOwner;
  const result = await answerWithKnowledge("private-owner-42", "Question", {
    retrieveKnowledge: async owner => {
      receivedOwner = owner;
      return [{ topic: "Private", summary: "Owner-scoped note", sources: [
        { title: "Source", url: "https://example.com/private", snippet: "Evidence" },
      ] }];
    },
    liveSearch: false,
    synthesizeResearch: async ({ sources }) => ({
      answer: "Private evidence [S1].",
      citations: [sources[0]],
      provider: "test",
      fallback_used: false,
    }),
  });
  assert.equal(receivedOwner, "private-owner-42");
  assert.equal(result.saved_knowledge_used, true);
  assert.equal(result.web_search_used, false);
  assert.equal(result.citations[0].url, "https://example.com/private");
});
