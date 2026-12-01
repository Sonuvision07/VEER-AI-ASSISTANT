# Deploy on Hugging Face Spaces (Docker)

This is a deployment scaffold, not a completed hosted instance. Create a private Docker Space, upload this bridge folder contents, and set Space secrets:

- `VEER_OPENJARVIS_ENABLED=1`
- `VEER_BRIDGE_TOKEN` (random 32+ character secret)
- OpenJarvis engine configuration variables / credentials required by the chosen engine

Space build may fail if OpenJarvis dependencies or native compilation exceed Space resources. Verify build and health endpoint before configuring the Android app. Keep the Space private where possible. Do not add secrets to GitHub source files.

After successful deployment, use the HTTPS Space URL ending in `/run` and token in VEER app settings. This scaffold does not deploy automatically; account access and secret configuration are required.
