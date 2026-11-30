# Android integration notes

OpenJarvis is a Python framework (Python >=3.11) and its upstream desktop installation relies on compatible host tooling. It should not be copied into a standard Android APK as-is.

## Proposed flow
1. Kotlin app sends user query and optional attachment to VEER backend over HTTPS.
2. Backend validates session, permissions, limits and payload.
3. Backend invokes OpenJarvis runtime/agent or falls back to VEER providers.
4. Backend returns response, citations and action proposals.
5. Sensitive actions require explicit user confirmation on Android.

## Android constraints
- HTTPS and authentication; no provider credentials in APK.
- Wake word and microphone use Android permission and foreground-service rules.
- Agent cannot silently perform sensitive actions (calls, messages, purchases, account changes).
- Handle timeouts, cancellation, retry/backoff, offline/DNS, 429 and 5xx errors.

## Phases
A. Host/deployment feasibility and API design. B. Backend adapter and health/error mapping. C. Kotlin client and streaming UI. D. Tool allow-list and confirmation UX. E. automated tests and physical device verification.

No implementation or test phase is marked complete until verified.