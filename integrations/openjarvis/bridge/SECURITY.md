# Security requirements

- Keep this bridge private and bind locally by default. Public exposure requires HTTPS/TLS, firewalling, rate limiting, monitoring, and secure secret storage.
- `VEER_BRIDGE_TOKEN` must be a random secret (32+ characters). Never commit it, log it, or place it in the Android APK.
- The bridge requires a Bearer token for `POST /run`; health reveals only a minimal version/status.
- The SDK adapter does not pass tools to the agent. Keep it that way until a reviewed allowlist and VEER approval gate are implemented.
- Treat prompts and model output as untrusted; do not use model output to execute commands.
- Do not expose secrets, stack traces, environment variables, or raw logs in API responses.
- Add quotas and rate limiting before any deployment beyond localhost.
