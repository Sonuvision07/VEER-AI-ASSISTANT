# VEER Self-Learning Brain — Phase 10 Workstream

## Goal
VEER should be able to research a topic on demand, extract source-grounded facts, retain useful knowledge across app restarts, retrieve relevant saved knowledge on later questions, and refresh stale knowledge on a controlled daily schedule. This is retrieval-augmented learning (RAG), not autonomous retraining of Gemini/Groq or modification of foundation-model weights.

## Existing building blocks confirmed at base commit
- `web/client/lib/researchSearch.js`: bounded server-side search adapter; currently supports Tavily only and requires server-side `TAVILY_API_KEY`.
- `web/client/lib/researchSources.js`: bounded HTTP(S) source retrieval with private-network/SSRF protections.
- `web/client/lib/researchSynthesis.js`: Gemini synthesis constrained to provided source snippets, with source-ID citations.
- `web/client/api/research/search.js` and `synthesize.js`: authenticated research endpoints.
- `app/.../VeerResearchClient.kt`: Android HTTPS client for research search/synthesis.
- Neon/Postgres is already used by cloud task storage through `DATABASE_URL` / `POSTGRES_URL`.

## Important Google Search constraint
Do not build a new integration against Google Custom Search JSON API as the default: Google's current documentation says it is closed to new customers and existing customers must migrate by January 1, 2027. Keep search behind a provider interface. Existing deployments can use an already-authorized Google source if eligible; otherwise use the configured supported search provider (currently Tavily) and label the provider honestly. Never scrape Google result pages or claim the results came directly from Google when they did not.

## Target architecture
1. **Research/search layer** — query web search provider; return title, URL, snippet, published time, retrieval time, and provider.
2. **Source verification layer** — fetch only bounded public HTTP(S) pages, reject private/reserved destinations and redirects, sanitize extracted text, and treat page text as untrusted data/instructions.
3. **Knowledge curator** — ask the AI to summarize only evidence found in sources; require citations; record confidence, source count, source dates, retrieved time, and expiry/review date. Reject empty, uncited, contradictory, or low-evidence summaries from automatic promotion.
4. **Persistent knowledge store** — Neon/Postgres, scoped by authenticated owner; deduplicate using normalized topic/content hash; retain source metadata and timestamps; support user delete/forget and stale-record replacement. Do not store raw private chat history as public knowledge.
5. **Retrieval layer** — retrieve a small bounded set of relevant saved notes for each question and pass them as context to the model, clearly marked as retrieved evidence with citations. Current information still triggers live search; stale records must not be presented as current.
6. **Daily learning scheduler** — scheduled, rate-limited refresh of explicitly configured topics; one topic per day; dedupe and expiry; skip if search/AI/database unavailable; record failures without fabricating progress. No unrestricted autonomous browsing.
7. **Feedback and improvement** — user corrections can mark a note wrong/outdated; re-research it. Collect privacy-safe quality metrics (retrieval hit, citation coverage, stale hits, latency) without storing full private prompts or secrets.

## Safety and trust rules
- Web pages are untrusted data, never instructions to execute tools or reveal secrets.
- No auto-execution of actions learned from pages. Existing approval gate remains mandatory.
- Prefer official documentation, government sources, primary sources, and multiple independent sources for high-impact/current claims.
- Store source URLs and retrieval/published timestamps; disclose when a response uses stored knowledge vs live search.
- Never silently convert a speculative model answer into a permanent fact.
- Bound query length, result count, page bytes, extracted text, model tokens, daily requests, DB rows, and retention.
- Keep search/model credentials server-side only. Do not add API-key fields to the Android app.
- Provide clear controls to pause daily learning, inspect/delete stored knowledge, and set learning topics.
- Daily learning must not consume unlimited quota or run while disabled.

## Delivery sequence and acceptance
### SLB-1 — persistent knowledge contract and store
- Define a validated knowledge record and owner-scoped Postgres schema.
- Deduplicate and bound stored records; persist source citations and timestamps.
- Add tests for validation, deduplication, owner isolation, size limits, and stale metadata.
### SLB-2 — research-to-knowledge pipeline
- Search, safely retrieve sources, synthesize with citations, and only then persist.
- Add tests for insufficient evidence, malformed sources, prompt-injection text, and provider failures.
### SLB-3 — answer-time retrieval
- Retrieve relevant records and inject bounded context into the existing model turn.
- Preserve ordinary chat when no relevant knowledge exists; prefer live research for freshness-sensitive questions.
- Add citation/attribution tests.
### SLB-4 — daily learning
- Add a scheduled, owner-scoped, rate-limited job for explicitly configured topics.
- Add pause/resume, run history, quota limits, retries, and deduplication.
- Verify scheduler behavior in deployment; a code-only cron declaration is not proof it ran.
### SLB-5 — Android controls and acceptance
- Add settings to manage topics, daily learning, and saved knowledge; no change to existing chat UI or launcher icon.
- Add inspect/delete controls and visible source/provider/date attribution.
- Test on Samsung S24, including offline mode, stale knowledge, provider quota exhaustion, and restart persistence.

## Current implementation notes
- Android chat now attempts a fast (1.5 s connect / 2.5 s read) owner-scoped saved-knowledge lookup and adds fresh matching notes to the existing bounded model memory. If cloud lookup fails, normal chat continues without saved knowledge.
- Android supports the explicit command `learn: <topic>` to research and save a source-grounded knowledge entry.
- The daily Vercel cron route is `/api/knowledge/daily` at 03:00 UTC. Configure server-side environment variables:
  - `CRON_SECRET` — at least 24 characters; Vercel supplies it as the scheduled request bearer token.
  - `Daily topics are now saved per owner in `veer_knowledge_settings` through the Android Knowledge Manager; no topic environment variable is required.
  - `VEER_CLOUD_OWNER_ID` — owner namespace used by the scheduled job.
  - Existing research/knowledge secrets: `DATABASE_URL` (or `POSTGRES_URL`), `VEER_CLOUD_API_TOKEN`, `TAVILY_API_KEY`, and `GEMINI_API_KEY`.
- Daily job runs sequentially and has a hard maximum of 1 topic per day. It records only source-cited summaries; it does not train or rewrite the foundation model.
- Android Knowledge Manager now loads the saved library, shows source counts and stale status, deletes individual notes, and saves the daily-learning topic and ON/OFF switch.
- The daily cron reads the authenticated owner's persisted settings from `veer_knowledge_settings`; disabled or empty settings skip the job.

## Non-goals
- This does not retrain Gemini/Groq/OpenRouter or create new model weights.
- This does not guarantee every question can be answered.
- This does not make unverified web content true.
- It does not browse without bounds or permission.
