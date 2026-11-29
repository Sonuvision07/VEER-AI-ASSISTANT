# Provider Vault Inference Integration

The server provider resolver now loads encrypted per-owner credentials from the existing `veer_provider_credentials` table when both database and encryption configuration are present.

Required server-only environment:
- `DATABASE_URL` or `POSTGRES_URL`
- `VEER_CREDENTIAL_ENCRYPTION_KEY`: exactly 64 hexadecimal characters (32 bytes)
- `VEER_CLOUD_OWNER_ID`: optional owner partition; defaults to `primary`

The chat and health routes use the same vault-aware provider list. Environment-configured keys take precedence over saved vault keys for the same provider. If the database is unavailable or vault configuration is incomplete, the resolver falls back to environment-configured providers only.

Security notes:
- Decryption happens only in the server process. Plaintext keys are passed to the provider adapter and are never included in health responses.
- The resolver reads the existing encrypted table; it does not create a credential-save endpoint or accept browser-supplied keys.
- A vault read/decryption failure does not expose the saved key and does not take down environment-configured providers.
- Configure a distinct owner ID per deployed user/account. The default `primary` is only suitable for a single-owner deployment.
- Do not enable multi-user vault access until the owner identity is derived from authenticated server-side identity, not a caller-controlled header or request field.
- API key billing and provider quotas remain the responsibility of the provider account.

This is a server-side inference integration, not a claim that OAuth model sign-in is enabled.


## Persistent provider circuit state (Step 12)

Apply `migrations/012_veer_provider_health.sql` to the same PostgreSQL database configured by `DATABASE_URL` (or `POSTGRES_URL`). The migration creates `veer_provider_health`, keyed by server-derived `VEER_CLOUD_OWNER_ID` and provider ID. It stores only failure counts, cooldown/probe state and timestamps — never API keys, prompts or responses.

When the table is available, the chat route uses a conditional PostgreSQL UPSERT to reserve the single half-open probe atomically across server instances. Success resets the shared circuit; transient failures increment the shared count. The health endpoint reads persisted state. If the database/table is unavailable, inference falls back to process-local state rather than failing chat.

The default owner `primary` remains single-owner only. Do not use it for multi-user deployments; bind `VEER_CLOUD_OWNER_ID` to authenticated server-side identity before enabling shared multi-user operation. Persistent behavior is active only after the migration is applied.
