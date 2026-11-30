# VEER Android ↔ agent backend contract (specification)

Suggested authenticated API:
- `GET /api/agent/health`: readiness status, no secrets in response.
- `POST /api/agent/chat`: request `{session_id, message, attachments?}` and response `{reply, sources?, actions?}` or stream.
- `POST /api/agent/action/confirm`: executes only a previously proposed action with explicit user confirmation.

These endpoints are a contract proposal, not implemented endpoints. Keep secrets server-side, use a scoped allow-list, and treat agent output as untrusted. Never execute arbitrary shell/code emitted by an agent.