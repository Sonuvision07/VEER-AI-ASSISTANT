# VEER Knowledge Bootstrap Runtime

## What is implemented

- A versioned seed curriculum with five packs: foundation, India, technology, career, and life skills.
- 60+ curated learning topics, not copied model weights or private model training data.
- Authenticated `POST /api/knowledge/bootstrap` endpoint.
- Resumable cursor using `pack` and `start_index`; a client can continue from the returned `next_index`.
- Batch size is capped at 3 and topics are processed sequentially to protect free API quotas.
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
- The existing research provider currently uses Tavily search and Gemini synthesis. Groq/OpenRouter are not yet wired as independent research synthesizers in this pipeline.
- The system stores VEER's own concise cited summaries and source metadata, not full copyrighted books, private datasets, model weights, or provider system prompts.
- Source licensing is not automatically guaranteed by search results. Before adding any bulk corpus, its license/reuse terms must be reviewed. The seed importer uses bounded source snippets and retains attribution URLs.
- API runtime still requires the configured backend database, owner token, Tavily key, Gemini key, and deployment. Samsung device testing remains separate.

## Verification

Unit tests cover catalog size, single-topic bounded batches, resumable cursor behavior, final-batch completion, and invalid inputs. Full web CI and live API testing are required before declaring this runtime production-ready.
