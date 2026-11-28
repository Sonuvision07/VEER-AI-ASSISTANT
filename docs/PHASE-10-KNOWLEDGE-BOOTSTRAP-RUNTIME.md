# VEER Knowledge Bootstrap Runtime

## What is implemented

- A versioned seed curriculum with five packs: foundation, India, technology, career, and life skills.
- 64 curated learning topics, not copied model weights or private model training data.
- Authenticated `POST /api/knowledge/bootstrap` endpoint.
- Resumable cursor using `pack` and `start_index`; a client can continue from the returned `next_index`.
- Batch size is fixed at 1 topic per request and topics are processed sequentially to protect free API quotas.
- Each topic reuses the existing citation-gated `learnTopic` flow and owner-scoped Postgres knowledge store.
- Failed topics are reported individually; callers can retry from the failed topic's index. Repeated successful imports are deduplicated by the existing knowledge store.
- No chat blocking: this is an explicit background/bootstrap API, separate from chat requests.

## API

Authenticated POST request:

```json
{ "pack": "foundation", "start_index": 0, "batch_size": 1 }
```

Continue with the response's `next_index` until `done: true`. Supported packs: `foundation`, `india`, `technology`, `career`, `life_skills`.

## Important limitations

- The initial target is 60+ curriculum topics, not 70% of the hidden knowledge of Gemini, Grok, or Claude.
- Research synthesis supports Gemini, Groq, and OpenRouter server-side keys with configurable primary-provider selection and automatic fallback. Web search still uses the existing Tavily integration. OpenRouter can route to a compatible model selected by `OPENROUTER_MODEL` (including supported Claude/Grok routes, subject to provider access and billing).
- The system stores VEER's own concise cited summaries and source metadata, not full copyrighted books, private datasets, model weights, or provider system prompts.
- Source licensing is not automatically guaranteed by search results. Before adding any bulk corpus, its license/reuse terms must be reviewed. The seed importer uses bounded source snippets and retains attribution URLs.
- API runtime requires the configured backend database, owner token, Tavily key, at least one configured research provider key, and a successful deployment. Supported server-only environment variables: `GEMINI_API_KEY`, `GROQ_API_KEY`, `OPENROUTER_API_KEY`, optional `VEER_RESEARCH_PROVIDER` (`gemini`, `groq`, `openrouter`), `GEMINI_MODEL`, `GROQ_MODEL`, and `OPENROUTER_MODEL`. Never place these keys in Android code or client settings. Samsung device testing remains separate.

## Verification

Unit tests cover catalog size, single-topic bounded batches, resumable cursor behavior, final-batch completion, invalid inputs, provider selection, citation filtering, and provider fallback. Android CI builds the app and runs its unit tests for Phase 10 pull requests. Live API and Samsung device testing are still required before declaring this runtime production-ready.
