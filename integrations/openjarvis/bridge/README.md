# VEER OpenJarvis Bridge

Python 3.11+ authenticated bridge adapter to OpenJarvis SDK. It exposes a plain-text query only; no tool execution is enabled.

## Setup

```bash
python -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
```

Configure a supported OpenJarvis inference engine. Set `VEER_OPENJARVIS_ENABLED=1`, `VEER_BRIDGE_TOKEN` to a random secret of at least 32 characters, and optionally `OPENJARVIS_CONFIG`, `OPENJARVIS_ENGINE`, `OPENJARVIS_MODEL`.

Run locally: `uvicorn app:app --host 127.0.0.1 --port 8788`.

For requests to `POST /run`, send JSON `{"prompt":"..."}` and header `Authorization: Bearer <VEER_BRIDGE_TOKEN>`. The token must be kept secret. Do not expose this bridge publicly without TLS, rate limiting, monitoring, and a reviewed deployment.

`GET /health` is a non-authenticated, minimal health check. The adapter uses SDK ask() with tools disabled; Android integration is still pending.
