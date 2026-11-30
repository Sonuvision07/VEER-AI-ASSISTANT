# Security requirements before enabling execution

- Add bearer-token authentication and token rotation.
- Deploy only behind HTTPS; bind locally during development.
- Add per-user authorization, rate limits, and bounded request/response sizes.
- Runner must enforce a tool allowlist and deny shell/file/device actions by default.
- Require explicit VEER approval for sensitive or irreversible actions.
- Treat prompt contents, tool output and retrieved webpages as untrusted.
- Do not expose secrets, stack traces, environment variables, or raw logs in responses.
- Test the runner and Android client with adversarial input before deployment.
