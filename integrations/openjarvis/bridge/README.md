# VEER OpenJarvis Bridge

Python 3.11+ bridge adapter to the OpenJarvis SDK. It exposes a plain-text model query only; no tool execution is enabled by this adapter.

## Setup

```bash
python -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
```

Set `VEER_OPENJARVIS_ENABLED=1` only after configuring a supported OpenJarvis inference engine and its credentials/configuration. Optional variables: `OPENJARVIS_CONFIG`, `OPENJARVIS_ENGINE`, `OPENJARVIS_MODEL`. Start with `uvicorn app:app --host 127.0.0.1 --port 8788`.

The bridge binds localhost by default in these instructions. Before network exposure, implement authentication, HTTPS, authorization, rate limiting, audit logging, and response/request limits. The adapter currently runs simple SDK `ask()` queries without tools; it does not yet integrate Android actions or connect the Android app.
