# VEER AI Brain Performance — Priority Workstream

## User-visible goal
Make VEER respond promptly and reliably in Hindi/Hinglish. Targets are engineering acceptance goals, not guarantees:
- Exact greetings and deterministic local commands: p95 <= 1 second.
- Short cloud chat on a healthy network: p50 <= 5 seconds and p95 <= 10 seconds, measured from Send tap to first visible token.
- If first-token latency exceeds 3 seconds, show a truthful connection/response status; never simulate thinking or fabricate a reply.
- Complex multi-step tasks may exceed 10 seconds; show incremental progress and allow cancellation.

## Confirmed baseline issues from current source
- Android Gemini and compatible-provider HTTP transports use 10-second connect and 25-second read timeouts.
- The normal provider transports buffer the full response before the UI receives it; there is no token streaming in these paths.
- MainActivity's Gemini chat path tries model names sequentially, increasing latency when a model is unavailable.
- The plan/intent classifier exists, but PR #87 documents that it is not wired into MainActivity/runtime.
- The current PR's provider credentials are stored on the Android client. This does not meet the requested published-app model where users never enter API keys.
- PR #87 is still draft; CI success does not prove live provider credentials, backend connectivity, or Samsung S24 performance.

## Required implementation order
1. **Remove false demo behavior:** identify every demo/mock reply path and ensure production chat never silently returns canned demo text. Missing backend/provider configuration must show a clear actionable error.
2. **Wire fast local routing:** exact greetings, simple acknowledgements, and safe deterministic phone commands should resolve locally without waiting for a cloud model. Do not route general knowledge questions to canned replies.
3. **Use one production AI gateway:** Android app calls VEER-owned HTTPS backend. Provider credentials stay in backend environment secrets; no API-key entry or provider-key settings in the published app. Do not ship placeholder/demo credentials.
4. **Stream first token:** use a streaming transport (SSE or equivalent) from backend to Android UI. Render partial assistant text as it arrives; stop the spinner when first content arrives. Keep structured tool calls separate and validate them before execution.
5. **Bound latency and retries:** set explicit connect, first-byte, idle, and total deadlines; avoid sequential model-name probing on every request; retry only transient failures, at most once per alternate provider, and do not retry quota/auth failures blindly.
6. **Provider health and fallback:** backend keeps a health/circuit-breaker view and routes to a configured backup without exposing provider details to end users. Never report a backup as active unless the backend actually selected it.
7. **Reduce prompt overhead:** send only bounded relevant memory and recent turns; cap output tokens for short chat; use stronger/longer reasoning only for complex tasks.
8. **Observability without secrets:** record request ID, selected model family, time-to-first-token, total latency, status class, and fallback reason. Never log API keys, OAuth tokens, full private prompts, or message bodies.
9. **Performance tests:** unit tests for greeting/router; transport tests for timeouts, cancellation, partial chunks, malformed streams, and fallback; backend tests for rate limits and secret isolation.
10. **Real-device acceptance:** measure 20 short Hindi/Hinglish prompts on Samsung S24 over Wi-Fi and mobile data. Report p50/p95 first-token and completion latency, failures, and provider fallback counts.

## Release gates
- No demo response path reachable in production chat.
- No API-key settings or client-side provider secrets in the published APK.
- First-token streaming works and cancellation closes the in-flight request.
- No endless spinner; every request ends in a reply or a clear error.
- CI passes and Samsung S24 manual test report is recorded.
- Existing chat UI and launcher icon remain unchanged.
