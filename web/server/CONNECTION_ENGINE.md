# VEER external connection engine foundation

This iteration adds a metadata-only catalog and readiness endpoint, not live OAuth/MCP authentication.

Before activation, VEER must implement:
- OAuth authorization-code flow with PKCE, unpredictable state and exact redirect URI validation.
- CSRF-resistant callback and authorization state bound to the initiating user/session.
- Encrypted token storage, restricted access, rotation, revocation and deletion.
- User authentication/session protection on all connect/disconnect endpoints.
- MCP server allow-listing, transport restrictions, tool permission/approval gates, and audit logging.
- Provider-specific app registration and redirect URI configuration.

The catalog intentionally contains no credentials or token data. It advertises integrations as planned until those prerequisites are deployed and tested.
