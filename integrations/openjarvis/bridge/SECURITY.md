# Security requirements

- Keep this bridge private, bind locally, and do not expose it publicly without authentication and HTTPS.
- Add per-user authorization, rate limits, audit logging, and request/response size limits before deployment.
- This SDK adapter intentionally does not pass tools to the agent. Keep it that way until a reviewed tool allowlist and VEER approval gate are implemented.
- Treat prompts and model output as untrusted.
- Do not expose secrets, stack traces, environment variables, or raw logs in responses.
- Test runner and Android client with adversarial input before deployment.
