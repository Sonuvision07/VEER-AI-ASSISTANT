# VEER × OpenJarvis integration

This integration package adapts OpenJarvis as a companion agent engine for VEER, not as a direct Android embedded Python app. OpenJarvis upstream requires a Python 3.11+ compatible environment and its desktop/server dependencies.

## Architecture
- Android Kotlin app: UI, voice, permission handling and native actions.
- Secure VEER backend: authentication, routing, agent orchestration and provider secrets.
- OpenJarvis runtime: hosted on a compatible server or device environment; Android communicates via HTTPS.

See `ANDROID_INTEGRATION.md` and `android-bridge-contract.md` for implementation plan and API contract.

**Status:** design/starter only. Adapter implementation, service deployment, and device testing are not complete.