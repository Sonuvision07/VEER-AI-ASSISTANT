import { createHmac, randomBytes, timingSafeEqual, createHash } from "node:crypto";

export type OAuthStatePayload = { sessionId: string; issuedAt: number; nonce: string };
const MAX_STATE_AGE_SECONDS = 10 * 60;

function b64url(value: Buffer): string { return value.toString("base64url"); }

/** Creates PKCE S256 material. Keep verifier server-side; send only challenge to provider. */
export function createPkcePair(): { verifier: string; challenge: string } {
  const verifier = b64url(randomBytes(32));
  const challenge = b64url(createHash("sha256").update(verifier).digest());
  return { verifier, challenge };
}

/** HMAC-signed OAuth state bound to the initiating authenticated session. */
export function createOAuthState(sessionId: string, secret: string, nowSeconds = Math.floor(Date.now() / 1000)): string {
  if (!sessionId || !secret || secret.length < 32) throw new Error("A session ID and 32+ character state secret are required.");
  const payload: OAuthStatePayload = { sessionId, issuedAt: nowSeconds, nonce: b64url(randomBytes(24)) };
  const encoded = b64url(Buffer.from(JSON.stringify(payload)));
  const signature = createHmac("sha256", secret).update(encoded).digest();
  return encoded + "." + b64url(signature);
}

/** Rejects malformed, forged, expired, future-dated and cross-session state values. */
export function verifyOAuthState(state: string, expectedSessionId: string, secret: string, nowSeconds = Math.floor(Date.now() / 1000)): boolean {
  if (!state || !expectedSessionId || !secret || secret.length < 32) return false;
  const pieces = state.split(".");
  if (pieces.length !== 2) return false;
  const [encoded, suppliedSignature] = pieces;
  let actual: Buffer, supplied: Buffer, payload: OAuthStatePayload;
  try {
    actual = createHmac("sha256", secret).update(encoded).digest();
    supplied = Buffer.from(suppliedSignature, "base64url");
    if (supplied.length !== actual.length || !timingSafeEqual(actual, supplied)) return false;
    payload = JSON.parse(Buffer.from(encoded, "base64url").toString("utf8")) as OAuthStatePayload;
  } catch { return false; }
  const age = nowSeconds - payload.issuedAt;
  return payload.sessionId === expectedSessionId && typeof payload.nonce === "string" && payload.nonce.length >= 20 && Number.isInteger(payload.issuedAt) && age >= 0 && age <= MAX_STATE_AGE_SECONDS;
}
