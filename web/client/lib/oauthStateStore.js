import { createHash } from "node:crypto";
import { createOAuthState, verifyOAuthState } from "./oauthSecurity.js";

const STATE_TTL_MS = 10 * 60 * 1000;
const OWNER_ID = /^[A-Za-z0-9._:@-]{1,128}$/;

function hashState(state) {
  return createHash("sha256").update(state, "utf8").digest("hex");
}

function validOwner(ownerId) {
  if (typeof ownerId !== "string" || !OWNER_ID.test(ownerId)) {
    throw new TypeError("A valid authenticated owner ID is required");
  }
  return ownerId;
}

export async function ensureOAuthStateSchema(sql) {
  await sql`CREATE TABLE IF NOT EXISTS veer_oauth_states (
    state_hash CHAR(64) PRIMARY KEY,
    owner_id TEXT NOT NULL,
    provider TEXT NOT NULL,
    redirect_uri TEXT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
  )`;
  await sql`CREATE INDEX IF NOT EXISTS veer_oauth_states_expiry_idx ON veer_oauth_states(expires_at)`;
}

/** Issue state bound to an authenticated owner and persist only its SHA-256 hash. */
export async function issueOAuthState({ sql, ownerId, provider, redirectUri, secret, now = Date.now() }) {
  const owner = validOwner(ownerId);
  await ensureOAuthStateSchema(sql);
  const state = createOAuthState({ provider, redirectUri, secret, now, ttlMs: STATE_TTL_MS });
  const expiresAt = new Date(now + STATE_TTL_MS).toISOString();
  await sql`INSERT INTO veer_oauth_states (state_hash, owner_id, provider, redirect_uri, expires_at)
    VALUES (${hashState(state)}, ${owner}, ${provider}, ${redirectUri}, ${expiresAt})
    ON CONFLICT (state_hash) DO NOTHING`;
  return { state, expiresAt };
}

/** Atomically consume state once; replay, expiry, wrong owner/provider/callback all fail closed. */
export async function consumeOAuthState({ sql, state, ownerId, provider, redirectUri, secret, now = Date.now() }) {
  const owner = validOwner(ownerId);
  const verified = verifyOAuthState(state, { secret, provider, redirectUri, now, maxAgeMs: STATE_TTL_MS });
  if (!verified.ok) return { ok: false, error: verified.error };
  await ensureOAuthStateSchema(sql);
  const rows = await sql`UPDATE veer_oauth_states
    SET consumed_at = ${new Date(now).toISOString()}
    WHERE state_hash = ${hashState(state)}
      AND owner_id = ${owner}
      AND provider = ${provider}
      AND redirect_uri = ${redirectUri}
      AND consumed_at IS NULL
      AND expires_at > ${new Date(now).toISOString()}
    RETURNING state_hash`;
  if (!rows?.length) return { ok: false, error: "state_missing_expired_or_replayed" };
  return { ok: true, provider, redirectUri, ownerId: owner };
}
