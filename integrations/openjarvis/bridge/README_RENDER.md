# Deploy the bridge on Render (free test option)

Render's free web services can host a small FastAPI API at no cost within their limits. Free services sleep after 15 minutes of inactivity and may restart; the first request can be slow. Do not use for sensitive production workloads.

## Deploy from GitHub using a phone browser

1. Sign in to Render and choose **New > Web Service**.
2. Connect the GitHub repo `Sonuvision07/VEER-AI-ASSISTANT`.
3. Set the service Root Directory to `integrations/openjarvis/bridge`.
4. Select the free instance type if available.
5. Build command: `pip install -r requirements.txt`
6. Start command: `uvicorn app:app --host 0.0.0.0 --port $PORT`
7. Add runtime environment variables in the Render Environment settings:
   - `VEER_OPENJARVIS_ENABLED`: `1`
   - `VEER_BRIDGE_TOKEN`: use a unique random secret at least 32 characters long
   - `OPENJARVIS_ENGINE` and `OPENJARVIS_MODEL` if required for your selected engine
   - any required provider credentials/configuration for your engine
8. Deploy and wait for the service to finish building.

## Verify

- Open `https://YOUR-SERVICE.onrender.com/health`. It should return a small JSON status object.
- The `/run` endpoint requires a Bearer token. Do not paste the token into public messages or commits.
- Configure VEER Android app's OpenJarvis endpoint as `https://YOUR-SERVICE.onrender.com/run` and token in its settings.
- Send a simple test prompt and verify a response.

## Limitations and security

- This bridge currently provides text-only model responses. No agent tools or command execution are enabled.
- Render Free services sleep after 15 idle minutes and can restart. Cold-start latency is expected.
- Ensure all provider secrets are set in Render's environment settings, never in the repository.
- The bridge is not production-hardened for public use. Consider access restrictions, abuse controls, and monitoring before wider exposure.
