import { neon } from "@neondatabase/serverless";
import { hashSessionToken } from "./auth.js";

const SESSION_DAYS = 7;

function database() {
  const url = process.env.DATABASE_URL || process.env.POSTGRES_URL;
  if (!url) throw new Error("Session storage is not configured.");
  return neon(url);
}

async function ensureSessionTable() {
  const sql = database();
  await sql`CREATE TABLE IF NOT EXISTS veer_owner_sessions (
    token_hash TEXT PRIMARY KEY,
    owner_id TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ
  )`;
  await sql`CREATE INDEX IF NOT EXISTS veer_owner_sessions_expiry_idx ON veer_owner_sessions (expires_at)`;
  return sql;
}

export function sessionExpiry(now = Date.now()): Date {
  return new Date(now + SESSION_DAYS * 24 * 60 * 60 * 1000);
}

export async function storeOwnerSession(token: string, expiresAt: Date, ownerId = process.env.VEER_CLOUD_OWNER_ID || "primary"): Promise<void> {
  if (!ownerId || ownerId.length > 128 || !Number.isFinite(expiresAt.getTime()) || expiresAt.getTime() <= Date.now()) {
    throw new Error("Invalid owner session details.");
  }
  const sql = await ensureSessionTable();
  await sql`INSERT INTO veer_owner_sessions (token_hash, owner_id, expires_at)
    VALUES (${hashSessionToken(token)}, ${ownerId}, ${expiresAt.toISOString()})
    ON CONFLICT (token_hash) DO UPDATE SET owner_id=EXCLUDED.owner_id, expires_at=EXCLUDED.expires_at, revoked_at=NULL`;
}

export async function findOwnerSession(token: string): Promise<{ ownerId: string; expiresAt: Date } | null> {
  const sql = await ensureSessionTable();
  const rows = await sql`SELECT owner_id, expires_at FROM veer_owner_sessions
    WHERE token_hash=${hashSessionToken(token)} AND revoked_at IS NULL AND expires_at > NOW()
    LIMIT 1`;
  if (!rows.length) return null;
  return { ownerId: String(rows[0].owner_id), expiresAt: new Date(rows[0].expires_at) };
}

export async function revokeOwnerSession(token: string): Promise<void> {
  const sql = await ensureSessionTable();
  await sql`UPDATE veer_owner_sessions SET revoked_at=NOW()
    WHERE token_hash=${hashSessionToken(token)} AND revoked_at IS NULL`;
}

export const OWNER_SESSION_MAX_AGE_SECONDS = SESSION_DAYS * 24 * 60 * 60;
