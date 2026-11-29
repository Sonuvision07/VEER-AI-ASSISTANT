import { retrieveKnowledge } from "./knowledgeStore.js";
import { searchWeb } from "./researchSearch.js";
import { fetchResearchSource } from "./researchSources.js";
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
  const fetchSource = dependencies.fetchResearchSource || fetchResearchSource;
  const runSynthesis = dependencies.synthesizeResearch || synthesizeResearch;
  const local = await retrieve(owner, query.trim(), { limit: 3 });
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
      const fetched = await Promise.all((web.results || []).slice(0, 3).map(async result => {
        try {
          const page = await fetchSource(result.url);
          return { title: page.title || result.title, url: page.url || result.url, snippet: (page.content || result.snippet || "").slice(0, 1800) };
        } catch {
          return { title: result.title, url: result.url, snippet: (result.snippet || "").slice(0, 1800) };
        }
      }));
      sources.push(...fetched.filter(s => s.snippet?.trim()));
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
    web_search_used: Boolean(web?.results?.length),
    web_search_provider: web?.provider || null,
  };
}
