import { ResearchSearchError, searchWeb } from "./researchSearch.js";
import { synthesizeResearch } from "./researchSynthesis.js";
import { saveKnowledge } from "./knowledgeStore.js";

export async function learnTopic(owner, topic, reviewDays = 30, dependencies = {}) {
  const runSearch = dependencies.searchWeb || searchWeb;
  const runSynthesis = dependencies.synthesizeResearch || synthesizeResearch;
  const persist = dependencies.saveKnowledge || saveKnowledge;
  if (typeof topic !== "string" || !topic.trim() || topic.trim().length > 240) {
    throw new ResearchSearchError("Learning topic must contain 1 to 240 characters");
  }
  if (!Number.isInteger(reviewDays) || reviewDays < 1 || reviewDays > 365) {
    throw new ResearchSearchError("Review period must be from 1 to 365 days");
  }
  const normalizedTopic = topic.trim();
  const search = await runSearch({ query: normalizedTopic, max_results: 5 });
  // Treat search-provider snippets as untrusted evidence. Never fetch arbitrary result URLs
  // in this learning path: doing so creates an SSRF/DNS-rebinding surface.
  const sources = (Array.isArray(search?.results) ? search.results : [])
    .slice(0, 5)
    .filter(result => typeof result?.url === "string" && typeof result?.snippet === "string" && result.snippet.trim())
    .map(result => ({
      title: typeof result.title === "string" ? result.title.slice(0, 300) : "Web source",
      url: result.url,
      snippet: result.snippet.slice(0, 1_800),
      publishedAt: typeof result.publishedAt === "string" ? result.publishedAt : null,
      retrievedAt: typeof result.retrievedAt === "string" ? result.retrievedAt : new Date().toISOString(),
    }));
  if (!sources.length) throw new ResearchSearchError("No usable search snippets were found; nothing was saved", 422);
  const research = await runSynthesis({ query: normalizedTopic, sources });
  if (!Array.isArray(research?.citations) || !research.citations.length) {
    throw new ResearchSearchError("The research answer had no valid source citations; nothing was saved", 422);
  }
  const saved = await persist(owner, {
    topic: normalizedTopic,
    summary: research.answer,
    sources: research.citations,
    confidence: 0.5,
    review_days: reviewDays,
  });
  return {
    saved: Boolean(saved),
    knowledge: saved,
    provider: research.provider,
    search_provider: search.provider,
    fallback_used: Boolean(research.fallback_used),
    citation_count: research.citations.length,
  };
}
