# VEER Plugin & Account Connections

Status: initial Connections UI is committed for the web client; Android Settings now surfaces configured AI-provider connections. Full API-key management for additional web providers and unified app OAuth connectors remain pending.

## Goal
Add a first-class Connections / Plugins area to VEER, similar in concept to ChatGPT's connected apps. Users can connect external AI providers and productivity services, inspect permissions, test, and disconnect them. A connection is not considered active until its credentials are validated.

## Connection categories
### AI model providers
- Google Gemini
- OpenAI / ChatGPT API
- Anthropic Claude
- xAI Grok
- OpenRouter (optional gateway for additional models)

Provider access methods must be explicit:
- API key: supported for the providers' developer APIs. The user enters the key in VEER's secure credential screen; it is never committed, logged, or sent in chat.
- OAuth / account sign-in: show only where the provider officially supports an applicable OAuth flow for this product. Do not pretend a consumer ChatGPT, Claude, Gemini, or Grok subscription login grants API access. Keep API-key and account-login states separate.

### Connected apps / tools
- GitHub
- Google Drive
- Gmail
- Google Calendar
- Future integrations through a connector registry.

## UX
1. Add a Connections entry in the main navigation/settings.
2. Show catalog cards with provider/app name, purpose, supported auth method, connection state, and a Connect / Manage action.
3. Connected details show account identifier (non-secret), granted scopes, last validation, Test connection, and Disconnect.
4. Provider settings expose default model, optional fallback order, and per-provider enable/disable.
5. Voice commands: Connect Gemini, show connected apps, test Claude connection, and disconnect GitHub. Destructive/disconnect actions require confirmation.
6. Explain when a connection needs a user-created API key or OAuth consent; never silently scrape browser sessions or reuse unrelated tokens.

## Architecture
- ConnectorDefinition: stable id, display name, category, description, supported auth methods, scopes, capability list, and setup URL.
- ConnectorConnection: connector id, owner/account id, auth type, status (disconnected, pending, connected, error, revoked), granted scopes, timestamps, and credential reference. Never store raw secrets in UI state or logs.
- ConnectorRegistry: central catalog and capability lookup.
- CredentialVault: Android Keystore-backed encrypted storage for device-only credentials; server-side OAuth tokens/API keys belong in a secret store with encryption at rest and per-user access controls. Do not store secrets in localStorage or source control.
- ConnectorAuthCoordinator: provider-specific OAuth PKCE or API-key validation; state/nonce validation, redirect allowlist, least-privilege scopes, token refresh/revocation, and safe error handling.
- ModelProviderRegistry: adapt connected model providers to the existing ModelGateway / VeerMultiProviderModelGateway; route only to providers whose credentials validate. Keep current Gemini/OpenAI/Claude adapters and add xAI as a separate adapter.
- ConnectorCapabilityRouter: expose Gmail/Drive/Calendar/GitHub capabilities to the agent through explicit tool schemas and the existing approval gate. A model provider connection alone must not grant device/app permissions.
- ConnectionAuditLog: record connect, validation, scope changes, disconnect and tool actions without recording secrets or message content.

## Security requirements
- Never hardcode keys or commit credentials.
- Never put provider secrets in APK resources, browser localStorage, analytics, crash reports, or logs.
- Prefer backend-mediated API calls for web clients; use Android Keystore only for device-held credentials.
- OAuth uses Authorization Code + PKCE where supported; validate state, issuer/audience, redirect URI, token expiry, and scopes.
- Use least-privilege scopes, explicit user consent, and the existing action approval gate for consequential actions.
- Disconnect removes stored credentials and invalidates cached sessions where supported.
- Rate-limit connection tests and provider calls; show quota/cost warnings for paid APIs.
- Never imply that a paid consumer subscription is equivalent to API credits.

## Delivery phases
1. Catalog and UI: Connections screen, provider cards, connection status, auth-method explanation, and secure setup entry points.
2. AI provider credentials: secure API-key add/validate/remove for Gemini, OpenAI, Claude, and xAI; add xAI adapter; integrate with existing model routing and fallback.
3. OAuth integrations: reusable PKCE coordinator and account linking for supported GitHub/Google services; verify official provider support before adding any OAuth button.
4. Tool connectors: map connected app capabilities into the agent tool catalog, preserve approval gates, and add test/disconnect flows.
5. Verification: unit tests for registry/auth state, security tests for secret redaction and OAuth state, integration tests with mocked providers, Android build, web build, and manual device test.

## Acceptance criteria
- A user can see all available integrations and distinguish Connected, Needs setup, Error, and Not supported.
- A user can connect and validate each supported provider using its documented auth method.
- A provider failure falls back only to a user-enabled configured provider; no silent unexpected provider switching.
- Disconnect prevents future calls using that credential.
- No secrets appear in source control, logs, localStorage, or exported diagnostics.
- Tests and build results are reported separately; a code change is not called complete until verified.