# VEER ElevenLabs Voice Backend

## What this adds

The server exposes `POST /api/voice/tts` as a private ElevenLabs text-to-speech proxy. The ElevenLabs API key stays on the server; it must never be placed in the Android app, GitHub source, or client configuration.

## Server environment

Configure these variables in the VEER backend host (for example, Render):

- `ELEVENLABS_API_KEY`: ElevenLabs API key.
- `ELEVENLABS_VOICE_ID`: voice ID selected for VEER.
- `ELEVENLABS_MODEL`: optional; defaults to `eleven_multilingual_v2`.

Do not commit secret values. Redeploy the backend after adding or changing environment variables.

## Request

Send a POST request with JSON and the existing VEER cloud bearer token:

```http
POST /api/voice/tts
Authorization: Bearer <VEER_CLOUD_TOKEN>
Content-Type: application/json
```

```json
{
  "text": "Namaste, main VEER hoon. Bataiye, kya madad karun?"
}
```

A successful response is `audio/mpeg` (MP3 bytes), not JSON. The text limit is 5,000 characters. The route is rate-limited to 12 requests per minute per client IP and uses a 45-second upstream timeout. A missing server configuration returns HTTP 503; an ElevenLabs quota/rate limit returns HTTP 429.

## Security and current scope

- The route uses the existing VEER cloud bearer-token check.
- API credentials are read only from server environment variables.
- The route does not store submitted text or generated audio.
- The Android app now has a client that calls this route using the saved VEER cloud HTTPS address and bearer token. It plays returned MP3 audio and falls back to Android TextToSpeech on network, quota, configuration, or playback errors.
- The Android integration is committed but still requires a passing CI build and a real-device voice test before it can be called verified.
