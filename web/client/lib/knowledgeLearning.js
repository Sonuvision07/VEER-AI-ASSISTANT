import { ResearchSearchError, searchWeb } from "./researchSearch.js";
import { fetchResearchSource } from "./researchSources.js";
import { synthesizeResearch } from "./researchSynthesis.js";
import { saveKnowledge } from "./knowledgeStore.js";

export async function learnTopic(owner, topic, reviewDays = 30, dependencies = {}) {
  const runSearch = dependencies.searchWeb || searchWeb;
  const fetchSource = dependencies.fetchResearchSource || fetchResearchSource;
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
  const fetched = await Promise.all(search.results.map(async result => {
    try {
      const page = await fetchSource(result.url);
      return {
        title: page.title || result.title,
        url: page.url,
        snippet: page.content.slice(0, 1_800),
        publishedAt: result.publishedAt,
        retrievedAt: page.fetchedAt,
      };
    } catch {
      return { ...result, snippet: result.snippet.slice(0, 1_800) };
    }
  }));
  const sources = fetched.filter(source => source.snippet?.trim()).slice(0, 5);
  if (!sources.length) throw new ResearchSearchError("No readable sources were found; nothing was saved", 422);
  const research = await runSynthesis({ query: normalizedTopic, sources });
  if (!research.citations.length) {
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
