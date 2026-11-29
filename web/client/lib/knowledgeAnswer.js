import { retrieveKnowledge } from "./knowledgeStore.js";
import { searchWeb } from "./researchSearch.js";
import { synthesizeResearch } from "./researchSynthesis.js";

/**
 * Assemble a cited answer from VEER's private saved knowledge and optional live web sources.
 * Saved notes are read-only here: this function does not auto-save new conclusions.
 */
export async function answerWithKnowledge(owner, query, dependencies = {}) {
  if (typeof query !== "string" || !query.trim() || query.trim().length > 500) {
    throw new Error("Question must contain 1 to 500 characters");
  }
  const retrieve = dependencies.retrieveKnowledge || retrieveKnowledge;
  const runSearch = dependencies.searchWeb || searchWeb;
  const runSynthesis = dependencies.synthesizeResearch || synthesizeResearch;
  let local = [];
  let savedKnowledgeRetrievalFailed = false;
  try {
    local = await retrieve(owner, query.trim(), { limit: 3 }) || [];
  } catch {
    // A private-store outage must not prevent an answer from independent live sources.
    // Do not expose database details or credentials in the answer response.
    savedKnowledgeRetrievalFailed = true;
  }
  const sources = [];
  for (const note of local || []) {
    for (const src of (Array.isArray(note.sources) ? note.sources : []).slice(0, 2)) {
      if (typeof src?.url !== "string" || typeof src?.title !== "string") continue;
      sources.push({
        title: "[VEER saved] " + (note.topic || src.title),
        url: src.url,
        snippet: [note.summary, src.snippet].filter(Boolean).join("\n").slice(0, 1800),
      });
    }
  }
  let web = null;
  if (dependencies.liveSearch !== false) {
    try {
      web = await runSearch({ query: query.trim(), max_results: 3 });
      // Search snippets are treated as untrusted text. Do not fetch arbitrary result URLs
      // from this answer path: doing so creates an SSRF/DNS-rebinding surface.
      const snippets = (web.results || []).slice(0, 3).map(result => ({
        title: typeof result.title === "string" ? result.title.slice(0, 300) : "Web source",
        url: result.url,
        snippet: typeof result.snippet === "string" ? result.snippet.slice(0, 1800) : "",
      }));
      sources.push(...snippets.filter(source => source.snippet.trim()));
    } catch (error) {
      if (!sources.length) throw error;
      web = { provider: null, error: error?.message || "web search unavailable" };
    }
  }
  const bounded = sources.slice(0, 5);
  if (!bounded.length) throw new Error("No saved or web sources available to answer");
  const synthesis = await runSynthesis({ query: query.trim(), sources: bounded });
  return {
    answer: synthesis.answer,
    citations: synthesis.citations,
    provider: synthesis.provider,
    fallback_used: Boolean(synthesis.fallback_used),
    saved_knowledge_used: (local || []).length > 0,
    saved_knowledge_count: (local || []).length,
    saved_knowledge_retrieval_failed: savedKnowledgeRetrievalFailed,
    web_search_used: Boolean(web?.results?.length),
    web_search_provider: web?.provider || null,
  };
}
