# VEER AI Knowledge Bootstrap Plan

## Goal

Give VEER broad, useful starting coverage without pretending to copy Gemini, Grok, or Claude model weights or private training data. The initial target is a measurable **70% coverage of VEER's agreed everyday task benchmark**, not 70% of another model's hidden knowledge.

## Knowledge sources

1. **Licensed public reference material**: official product/API documentation, government/public-service information, standards whose reuse terms permit it, and openly licensed educational/reference datasets.
2. **Provider-assisted synthesis**: ask configured Gemini, Groq-hosted models, OpenRouter models, and later Grok/Claude APIs to explain or cross-check a topic. Store only VEER-authored concise notes with source URLs, retrieval date, provider/model metadata, and license/provenance. Never attempt to extract hidden model weights, system prompts, private training data, or proprietary internal knowledge.
3. **Live retrieval**: for changing facts, retrieve current sources at answer time rather than treating a cached note as permanently true.
4. **User learning**: promote useful conversation learnings only after validation and user/privacy policy checks.

## Seed curriculum

Create versioned topic packs, loaded incrementally and deduplicated:
- General knowledge, science, maths, reasoning
- Hindi/English language, translation, writing
- Android, Windows, internet, troubleshooting, coding
- Education, careers, interview preparation
- India public services and common government processes
- Personal productivity, planning, email and document workflows
- Finance basics and consumer awareness (with high-stakes disclaimers and current-source checks)
- Health basics and safety (no diagnosis; prioritize official clinical/public-health sources)
- Media creation, YouTube workflows and digital skills

Each pack must have a manifest containing topic, source URL, publisher, license/reuse status, retrieved_at, content hash, language, trust tier, and refresh policy. Do not bulk-copy copyrighted books or paid knowledge bases.

## Ingestion and verification pipeline

1. Discover source documents from an allowlisted source registry.
2. Fetch only permitted public documents/APIs; obey robots, terms, rate limits, and license restrictions.
3. Parse and chunk with source URL and section/page metadata.
4. Normalize into short atomic notes; retain the original source reference.
5. Deduplicate by canonical URL and content hash.
6. Verify important claims against primary sources. For high-impact claims, require two independent reliable sources or mark as unverified and do not present as fact.
7. Store provenance, confidence, last-verified date, and expiry/review date.
8. Retrieve a small relevant set at chat time; cite it in the answer. If sources conflict or are stale, say so and re-fetch.
9. Keep user-specific memory separate from general knowledge. Never put secrets or private conversation data into the shared seed corpus.

## Provider roles

- Gemini: optional synthesis/research provider and Google-grounded lookup where enabled.
- Groq/OpenRouter: low-cost synthesis and cross-check providers using only configured models.
- Grok/Claude: optional adapters when the user configures valid API access; no dependency on paid subscriptions or unconfigured keys.
- Providers are teachers/reasoners, not the permanent database. VEER's source-backed knowledge store is the durable memory.

## Coverage measurement

Do not claim "70% of Gemini/Grok/Claude knowledge". Build a fixed benchmark of representative user tasks by domain and language. Report:
- benchmark questions answered with valid citations / total questions;
- source freshness and provenance completeness;
- factuality and contradiction rate;
- retrieval latency and API cost;
- percentage of seed-pack topics imported successfully.

The 70% target applies only to this benchmark and must be reported with its version and test results.

## Runtime behavior

- Fast path: local intent/greeting handling and cached knowledge retrieval.
- Normal path: retrieve saved notes, then call the configured AI provider.
- Freshness path: web/source retrieval for current facts.
- Learning path: save only citation-backed, deduplicated notes after validation.
- Background import: bounded batches, resumable jobs, quota-aware scheduling, and pause/resume controls. Never block chat while importing.

## Acceptance criteria

- Re-running an import is idempotent.
- Every stored note has provenance and a review/expiry policy.
- No unsupported claim of copying model knowledge or training another provider.
- Import failures do not break chat.
- Provider keys remain encrypted/server-side as appropriate and are never written to logs.
- Tests cover source validation, licensing metadata, deduplication, stale-note refresh, contradiction handling, and quota limits.
- A benchmark report demonstrates the measured coverage before the 70% target is claimed.

## Relationship to Phase 10 self-learning store

This plan extends the existing source-grounded knowledge store. It does not replace the current citation-gated learning, owner-scoped persistence, daily learning settings, or fast chat fallback. Implementation should reuse those APIs and schema rather than introduce a second knowledge database.
