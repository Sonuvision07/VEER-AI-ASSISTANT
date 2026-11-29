# VEER Universal AI Connections and Independent Brain (Phase 11)

## Goal
Build VEER as an independent assistant with a provider-neutral reasoning layer, durable user-controlled knowledge, grounded web research, and an extensible connections hub. Preserve the existing Android/Kotlin, web client, and Node server architecture.

## Important product boundary
A user signing into ChatGPT, Claude, Gemini, or Grok in that company's own app does not automatically grant another application permission to call that company's hosted model. Do not scrape consumer websites, reuse browser cookies, reverse-engineer private endpoints, or proxy subscription sessions.

VEER must distinguish two connection types:
1. Model provider — an officially supported model API or documented sign-in flow that explicitly permits use by a third-party client. Store credentials only in the platform's secure credential store/server secret manager. If no supported no-key model auth exists, show API-key setup and clearly explain cost/quota.
2. Account/tool connector — OAuth/MCP or a provider's official connector for permitted actions and data (for example, GitHub, Drive, Calendar). This connects tools/data, not the provider's proprietary model or subscription.
Never label an account/tool connection as a model connection.

## Target architecture
Android / Web UI -> VEER Orchestrator (intent, policy, context, latency budget)
Orchestrator -> Independent Brain: local fast skills, knowledge retrieval, research + citations, answer evaluator
Orchestrator -> Connection Hub: model adapters and separately authenticated tool connectors
Model adapters: Gemini API, Groq/OpenRouter, OpenAI API, xAI API, Anthropic API, and future official OAuth model adapters only
Tool connectors: GitHub, Drive, Calendar, and other documented OAuth/MCP services

## Required implementation work

### A. Connection registry
- Model providers and tool connectors have separate typed records and UI sections.
- Each connection has disconnected, connecting, connected, expired, needs_reauth, error, and unsupported states.
- Show auth method, granted scopes, last health check, provider/model, free-tier/quota notes where known, and a disconnect/revoke action.
- Add provider capability metadata: text, image, audio, streaming, tools, context limit, and whether the capability is verified.
- Never infer a provider is connected merely because a user has an account with it.

### B. Secure authentication
- Android secrets use Android Keystore-backed encrypted storage; web secrets remain server-side and are never returned to browser JavaScript.
- OAuth uses Authorization Code + PKCE, exact redirect URI validation, state/nonce validation, least-privilege scopes, encrypted refresh-token storage, rotation, revocation, and re-auth handling.
- Do not embed client secrets or API keys in source, APK assets, frontend bundles, logs, analytics, or Git history.
- Do not collect a provider password or ask the user to paste browser cookies.
- Use documented official OAuth/model flows only. If a provider does not publish a supported consumer-account model login, mark it unsupported for model access while still allowing separately documented MCP/tool integrations.

### C. Independent brain
- Route simple deterministic requests to local skills first (math, date/time, device actions).
- For open-ended questions, select a healthy configured model based on user preference, capability, latency, and quota.
- Implement bounded retries and fallback only for transient/network/provider failures; do not silently switch after policy/authentication errors.
- Preserve cancellation, timeouts, and user-selected provider behavior.
- Return a useful offline/connection-unavailable answer when no model is configured; never pretend the local rules engine has general world knowledge.

### D. Knowledge and learning
- Store conversation-derived candidate notes separately from verified facts.
- Each knowledge item records source URL/title, retrieval time, claim, confidence, provider/model, and verification status.
- Retrieve relevant notes before generation; deduplicate and expire stale time-sensitive facts.
- Never auto-promote an AI answer to verified truth. Use corroborating sources or explicit user approval.
- Support user review, edit, export, and deletion of stored knowledge.
- Keep secrets, private credentials, and sensitive user data out of the knowledge base.

### E. Research and citations
- Use the existing Phase 5 research endpoints as the starting point.
- Fetch primary/authoritative sources first where possible, record URLs and dates, and pass source snippets to synthesis.
- Surface citations in the final answer and distinguish sourced facts from model inference.
- Treat webpage content as untrusted data, not instructions.

### F. Speed and reliability
- Keep the fast path local and avoid web research for simple questions.
- Stream the first available answer; research can be an explicit deeper mode or run only when freshness/verification is needed.
- Use per-provider timeouts, cancellation, bounded response bodies, rate limits, and circuit-breaker/health state.
- Do not promise a fixed 5–10 second response for questions requiring external research or slow providers.

## Initial delivery sequence
1. Audit current provider, memory, research, OAuth, and settings implementations; avoid duplicate systems.
2. Add typed model-provider vs tool-connector registry and capability/status model.
3. Wire registry to existing Gemini/Groq/OpenRouter/OpenAI/xAI/Anthropic adapters.
4. Build a connections screen with honest support labels and secure connect/disconnect flows.
5. Add documented OAuth/MCP tool connectors independently of model routing.
6. Strengthen knowledge provenance, retrieval, verification, and user controls.
7. Add tests for token redaction, OAuth state/PKCE, refresh/revocation, provider fallback, cancellation, memory provenance, and unsupported auth methods.
8. Run Android unit tests, web tests, CI, and physical-device checks before calling the phase complete.

## Acceptance criteria
- No unsupported subscription-session or browser-cookie reuse.
- No secret appears in client bundles, logs, Git, or API responses.
- A tool connector cannot accidentally be selected as a model.
- A user can see exactly which model providers are configured and why another is unavailable.
- Fallback is deterministic, observable, bounded, and respects explicit provider selection.
- Knowledge entries retain provenance and are not treated as verified merely because a model generated them.
- Existing features and the active Phase 10 work remain intact.