# Deployment status and options

**Important:** Hugging Face Docker Spaces are not a dependable free hosting option for this bridge: current Hugging Face documentation indicates that Docker/Gradio CPU Basic hosting requires a paid subscription for ordinary personal accounts (ZeroGPU exception does not apply to this FastAPI Docker bridge).

For a no-cost test deployment, consider Render's free web service. It sleeps after 15 minutes idle, and the first request after sleep can be slow; it may restart and is not production-reliable. Follow `README_RENDER.md`.

If using paid Hugging Face Docker Space, create a Space with Docker SDK, copy the bridge folder contents, and configure Space secrets:
- `VEER_OPENJARVIS_ENABLED=1`
- `VEER_BRIDGE_TOKEN` (random secret, at least 32 characters)
- supported OpenJarvis engine config/credentials

After deployment, test `/health`, then configure the Android app using the HTTPS endpoint ending in `/run` and the bridge token. Keep secrets out of GitHub. The bridge currently exposes plain text model queries only; no tools/commands are enabled.
