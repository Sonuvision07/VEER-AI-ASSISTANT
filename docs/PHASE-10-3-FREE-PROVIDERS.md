# VEER Step 10.3 — Free API providers

## Selected configuration
Free mode uses this ordered fallback chain:
1. Google Gemini API
2. Groq-hosted open model (openai/gpt-oss-120b)
3. OpenRouter free-model router (openrouter/free)

The AUTO selector and provider dropdown expose only these three options. Older saved selections for paid providers migrate to AUTO. Existing legacy paid keys are not deleted, but they are not part of the free-mode provider order.

## Credential handling
- Gemini uses the existing encrypted API-key preference.
- Groq uses the existing encrypted Groq/Llama key preference.
- OpenRouter has a separate encrypted key preference.
- All are encrypted with Android Keystore AES-GCM through the existing secret helper.
- Keys are never embedded in source, build config, logs, prompts, or GitHub secrets.
- The Settings dialog has per-provider ON/OFF switches and an explicit connection test for each enabled, configured free provider. Each test sends a short “Reply with only OK” probe and shows PASS/FAIL; tests are user-initiated and consume provider quota.

## Quota and fallback behavior
- A local rolling-window guard stores only request timestamps in SharedPreferences (no prompts or credentials).
- Local safety ceilings: Gemini 8 requests/minute and 80/24h; Groq 25/minute and 900/24h; OpenRouter 18/minute and 45/24h.
- These are VEER-side conservative caps, not claims about vendor quota entitlements. Actual vendor quotas vary by account, model, and region.
- HTTP 429 and transient provider failures remain provider failures and can fall through to the next configured free provider.
- When fallback explicitly selects Groq or OpenRouter, the agent runtime receives that provider-first order rather than retrying the failed provider first.
- No automatic parallel fan-out is used.

## Automated coverage
VeerFreeProviderQuotaTest covers free-only provider order, selection priority, rolling minute/day ceilings, state reuse across runtime instances, and exclusion of paid providers. Android CI must pass the new unit tests and debug APK build before this step is CI-verified.

## Known limitations / manual acceptance
- Gemini free limits are account/model-specific and must be checked in Google AI Studio.
- OpenRouter's free model pool and model capabilities can change; openrouter/free is a router alias, not a guarantee of a particular model.
- A provider connection test verifies credentials and a minimal completion only; it does not prove tool calling, long-context behavior, or uptime.
- The local quota ledger is a client-side safety guard. Vendor-side quotas remain authoritative and may be lower.
- Physical Samsung S24 testing with the user's own keys is still required. Never send API keys in chat; enter them directly in VEER Settings.
