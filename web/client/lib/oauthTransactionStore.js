import { createCipheriv, createDecipheriv, createHash, randomBytes } from "node:crypto";
import { createOAuthState, verifyOAuthState, createPkcePair } from "./oauthSecurity.js";

const TTL_MS = 10 * 60 * 1000;
const OWNER_ID = /^[A-Za-z0-9._:@-]{1,128}$/;

function digest(value) {
  return createHash("sha256").update(value, "utf8").digest("hex");
}
function validOwner(ownerId) {
  if (typeof ownerId !== "string" || !OWNER_ID.test(ownerId)) {
    throw new TypeError("A verified authenticated owner ID is required");
  }
  return ownerId;
}
function encryptionKey(secret) {
  if (typeof secret !== "string" || Buffer.byteLength(secret, "utf8") < 32) {
    throw new TypeError("OAuth transaction encryption secret must contain at least 32 bytes");
  }
  return createHash("sha256").update(secret, "utf8").digest();
}
function encryptVerifier(verifier, secret) {
  const iv = randomBytes(12);
  const cipher = createCipheriv("aes-256-gcm", encryptionKey(secret), iv);
  const ciphertext = Buffer.concat([cipher.update(verifier, "utf8"), cipher.final()]);
  return {
    verifier_ciphertext: ciphertext.toString("base64url"),
    verifier_iv: iv.toString("base64url"),
    verifier_tag: cipher.getAuthTag().toString("base64url"),
  };
}
function decryptVerifier(row, secret) {
  const decipher = createDecipheriv("aes-256-gcm", encryptionKey(secret), Buffer.from(row.verifier_iv, "base64url"));
  decipher.setAuthTag(Buffer.from(row.verifier_tag, "base64url"));
  return Buffer.concat([
    decipher.update(Buffer.from(row.verifier_ciphertext, "base64url")),
    decipher.final(),
  ]).toString("utf8");
}

export async function ensureOAuthTransactionSchema(sql) {
  if (typeof sql !== "function") throw new TypeError("A database SQL client is required");
  await sql`CREATE TABLE IF NOT EXISTS veer_oauth_transactions (
    state_hash CHAR(64) PRIMARY KEY,
    owner_id TEXT NOT NULL,
    provider TEXT NOT NULL,
    redirect_uri TEXT NOT NULL,
    verifier_ciphertext TEXT NOT NULL,
    verifier_iv TEXT NOT NULL,
    verifier_tag TEXT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
  )`;
  await sql`CREATE INDEX IF NOT EXISTS veer_oauth_transactions_expiry_idx ON veer_oauth_transactions(expires_at)`;
}

/**
 * Start an owner-bound OAuth transaction. The PKCE verifier is encrypted server-side;
 * only its S256 challenge is returned for the provider authorization URL.
 */
export async function createOAuthTransaction({ sql, ownerId, provider, redirectUri, stateSecret, encryptionSecret, now = Date.now() }) {
  const owner = validOwner(ownerId);
  if (!Number.isSafeInteger(now)) throw new TypeError("Invalid transaction timestamp");
  const state = createOAuthState({ provider, redirectUri, secret: stateSecret, now, ttlMs: TTL_MS });
  const pkce = createPkcePair();
  const encrypted = encryptVerifier(pkce.verifier, encryptionSecret);
  const expiresAt = new Date(now + TTL_MS).toISOString();
  await ensureOAuthTransactionSchema(sql);
  await sql`INSERT INTO veer_oauth_transactions
    (state_hash, owner_id, provider, redirect_uri, verifier_ciphertext, verifier_iv, verifier_tag, expires_at)
    VALUES (${digest(state)}, ${owner}, ${provider}, ${redirectUri},
      ${encrypted.verifier_ciphertext}, ${encrypted.verifier_iv}, ${encrypted.verifier_tag}, ${expiresAt})
    ON CONFLICT (state_hash) DO NOTHING`;
  return { state, codeChallenge: pkce.challenge, codeChallengeMethod: pkce.method, expiresAt };
}

/** Verify and atomically consume a transaction once, then return its decrypted PKCE verifier. */
export async function consumeOAuthTransaction({ sql, state, ownerId, provider, redirectUri, stateSecret, encryptionSecret, now = Date.now() }) {
  const owner = validOwner(ownerId);
  const verified = verifyOAuthState(state, { secret: stateSecret, provider, redirectUri, now, maxAgeMs: TTL_MS });
  if (!verified.ok) return { ok: false, error: verified.error };
  await ensureOAuthTransactionSchema(sql);
  const rows = await sql`UPDATE veer_oauth_transactions SET consumed_at = ${new Date(now).toISOString()}
    WHERE state_hash = ${digest(state)} AND owner_id = ${owner} AND provider = ${provider}
      AND redirect_uri = ${redirectUri} AND consumed_at IS NULL
      AND expires_at > ${new Date(now).toISOString()}
    RETURNING verifier_ciphertext, verifier_iv, verifier_tag`;
  if (!rows?.length) return { ok: false, error: "transaction_missing_expired_or_replayed" };
  try {
    const codeVerifier = decryptVerifier(rows[0], encryptionSecret);
    if (!/^[A-Za-z0-9_-]{43,128}$/.test(codeVerifier)) return { ok: false, error: "invalid_pkce_verifier" };
    return { ok: true, ownerId: owner, provider, redirectUri, codeVerifier };
  } catch {
    return { ok: false, error: "pkce_verifier_decryption_failed" };
  }
}
