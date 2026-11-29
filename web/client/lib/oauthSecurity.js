import { createHash, createHmac, randomBytes, timingSafeEqual } from "node:crypto";

const STATE_TTL_MS = 10 * 60 * 1000;
const PROVIDER_ID = /^[a-z][a-z0-9-]{1,40}$/;

function secretKey(secret) {
  if (typeof secret !== "string" || Buffer.byteLength(secret, "utf8") < 32) {
    throw new TypeError("OAuth state secret must contain at least 32 bytes");
  }
  return secret;
}

function encode(value) {
  return Buffer.from(value, "utf8").toString("base64url");
}

function sign(value, secret) {
  return createHmac("sha256", secretKey(secret)).update(value).digest("base64url");
}

/** Create a short-lived, integrity-protected OAuth state value. Store no credentials in state. */
export function createOAuthState({ provider, redirectUri, secret, now = Date.now(), ttlMs = STATE_TTL_MS }) {
  if (typeof provider !== "string" || !PROVIDER_ID.test(provider)) throw new TypeError("Invalid OAuth provider");
  if (typeof redirectUri !== "string" || !/^https:\/\//.test(redirectUri)) throw new TypeError("OAuth redirect URI must use HTTPS");
  if (!Number.isSafeInteger(now) || !Number.isSafeInteger(ttlMs) || ttlMs < 1000 || ttlMs > STATE_TTL_MS) {
    throw new TypeError("Invalid OAuth state lifetime");
  }
  const payload = encode(JSON.stringify({ provider, redirectUri, issuedAt: now, nonce: randomBytes(24).toString("base64url") }));
  return payload + "." + sign(payload, secret);
}

/** Validate signature, provider, expiry and redirect URI before exchanging an OAuth code. */
export function verifyOAuthState(state, { secret, provider, redirectUri, now = Date.now(), maxAgeMs = STATE_TTL_MS }) {
  if (typeof state !== "string" || state.length > 2048) return { ok: false, error: "invalid_state" };
  const parts = state.split(".");
  if (parts.length !== 2 || !parts[0] || !parts[1]) return { ok: false, error: "invalid_state" };
  let expected;
  try { expected = Buffer.from(sign(parts[0], secret)); } catch { return { ok: false, error: "invalid_secret" }; }
  const supplied = Buffer.from(parts[1]);
  if (expected.length !== supplied.length || !timingSafeEqual(expected, supplied)) return { ok: false, error: "invalid_signature" };
  let payload;
  try { payload = JSON.parse(Buffer.from(parts[0], "base64url").toString("utf8")); } catch { return { ok: false, error: "invalid_state" }; }
  if (!payload || payload.provider !== provider || payload.redirectUri !== redirectUri ||
      typeof payload.nonce !== "string" || !Number.isSafeInteger(payload.issuedAt) ||
      !Number.isSafeInteger(now) || now < payload.issuedAt || now - payload.issuedAt > maxAgeMs) {
    return { ok: false, error: "state_mismatch_or_expired" };
  }
  return { ok: true, provider: payload.provider, redirectUri: payload.redirectUri, issuedAt: payload.issuedAt, nonce: payload.nonce };
}

/** Generate RFC 7636 PKCE verifier/challenge for public clients and OAuth code flows. */
export function createPkcePair() {
  const verifier = randomBytes(32).toString("base64url");
  const challenge = createHash("sha256").update(verifier).digest("base64url");
  return { verifier, challenge, method: "S256" };
}
