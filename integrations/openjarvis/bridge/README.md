# VEER OpenJarvis Bridge (backend-side prototype)

This prototype isolates the OpenJarvis Python runtime behind an HTTP bridge so the Android app does not bundle Python or framework dependencies.

## Status
- Bridge skeleton and request contract: added.
- Runtime execution: deliberately not wired yet. Configure a vetted adapter implementing the interface in `runner.py` before enabling requests.
- Android client: not yet connected.

## Run
Python 3.11+:

```bash
python -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
uvicorn app:app --host 127.0.0.1 --port 8788
```

Keep this service private, behind HTTPS and authentication when deployed. Never expose it publicly without auth, rate limiting, request limits and an allowlisted tool policy. Do not place API credentials in the Android APK.
