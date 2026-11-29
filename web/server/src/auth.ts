import { createHash, randomBytes, scrypt as scryptCallback, timingSafeEqual } from "node:crypto";
import { promisify } from "node:util";
import { neon } from "@neondatabase/serverless";

const scrypt = promisify(scryptCallback);
const PASSWORD_KEY_BYTES = 64;
const SESSION_TOKEN_BYTES = 32;
const SESSION_MAX_AGE_SECONDS = 60 * 60 * 24 * 30;
const SCRYPT_OPTIONS = { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 };

function database() {
  const url = process.env.DATABASE_URL || process.env.POSTGRES_URL;
  if (!url) throw new Error("Session storage is not configured. Set DATABASE_URL on the server.");
  return neon(url);
}

export async function createPasswordVerifier(password: string): Promise<string> {
  if (typeof password !== "string" || password.length < 12 || password.length > 1024) {
    throw new Error("Owner password must contain 12 to 1024 characters.");
  }
  const salt = randomBytes(16);
  const derived = await scrypt(password, salt, PASSWORD_KEY_BYTES, SCRYPT_OPTIONS) as Buffer;
  return `scrypt$${salt.toString("hex")}$${derived.toString("hex")}`;
}

export async function verifyPassword(password: string, verifier: string): Promise<boolean> {
  if (typeof password !== "string" || typeof verifier !== "string" || password.length > 1024) return false;
  const parts = verifier.split("$");
  if (parts.length !== 3 || parts[0] !== "scrypt" || !/^[a-f0-9]{32}$/i.test(parts[1]) || !/^[a-f0-9]{128}$/i.test(parts[2])) return false;
  const actual = await scrypt(password, Buffer.from(parts[1], "hex"), PASSWORD_KEY_BYTES, SCRYPT_OPTIONS) as Buffer;
  return timingSafeEqual(actual, Buffer.from(parts[2], "hex"));
}

export function createSessionToken(): string {
  return randomBytes(SESSION_TOKEN_BYTES).toString("base64url");
}

export function hashSessionToken(token: string): string {
  if (!/^[A-Za-z0-9_-]{40,60}$/.test(token)) throw new Error("Invalid session token.");
  return createHash("sha256").update(token, "utf8").digest("hex");
}

export function readCookie(cookieHeader: string | undefined, name: string): string | null {
  if (!cookieHeader || !/^[A-Za-z0-9_-]+$/.test(name)) return null;
  for (const part of cookieHeader.split(";")) {
    const separator = part.indexOf("=");
    if (separator < 0 || part.slice(0, separator).trim() !== name) continue;
    const value = part.slice(separator + 1).trim();
    return /^[A-Za-z0-9_-]{40,60}$/.test(value) ? value : null;
  }
  return null;
}

export function sessionCookie(token: string, secure: boolean, maxAgeSeconds = SESSION_MAX_AGE_SECONDS): string {
  if (!/^[A-Za-z0-9_-]{40,60}$/.test(token)) throw new Error("Invalid session token.");
  if (!Number.isInteger(maxAgeSeconds) || maxAgeSeconds < 1 || maxAgeSeconds > SESSION_MAX_AGE_SECONDS) {
    throw new Error("Session lifetime must be between 1 second and 30 days.");
  }
  return `veer_session=${token}; Path=/; HttpOnly; SameSite=Strict; Max-Age=${maxAgeSeconds}${secure ? "; Secure" : ""}`;
}

export function clearSessionCookie(secure: boolean): string {
  return `veer_session=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0${secure ? "; Secure" : ""}`;
}

export function isAllowedOrigin(origin: string | undefined, expectedOrigin: string): boolean {
  if (!origin) return false;
  try {
    const actual = new URL(origin);
    const expected = new URL(expectedOrigin);
    return actual.origin === expected.origin && (actual.protocol === "https:" || actual.hostname === "localhost" || actual.hostname === "127.0.0.1");
  } catch { return false; }
}

let sessionTableReady: Promise<void> | undefined;
async function ensureSessionTable() {
  if (!sessionTableReady) {
    sessionTableReady = (async () => {
      const sql = database();
      await sql`CREATE TABLE IF NOT EXISTS veer_owner_sessions (
        token_hash TEXT PRIMARY KEY,
        owner_id TEXT NOT NULL,
        expires_at TIMESTAMPTZ NOT NULL,
        created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
        revoked_at TIMESTAMPTZ
      )`;
      await sql`CREATE INDEX IF NOT EXISTS veer_owner_sessions_expiry_idx ON veer_owner_sessions (expires_at)`;
    })().catch(error => { sessionTableReady = undefined; throw error; });
  }
  await sessionTableReady;
  return database();
}

/** Persist only the SHA-256 token hash. The raw token is returned once for an HttpOnly cookie. */
export async function createOwnerSession(ownerId: string, maxAgeSeconds = SESSION_MAX_AGE_SECONDS) {
  if (!/^[a-zA-Z0-9_-]{1,80}$/.test(ownerId)) throw new Error("Invalid server owner identifier.");
  if (!Number.isInteger(maxAgeSeconds) || maxAgeSeconds < 1 || maxAgeSeconds > SESSION_MAX_AGE_SECONDS) {
    throw new Error("Session lifetime must be between 1 second and 30 days.");
  }
  const token = createSessionToken();
  const tokenHash = hashSessionToken(token);
  const sql = await ensureSessionTable();
  const rows = await sql`INSERT INTO veer_owner_sessions (token_hash, owner_id, expires_at)
    VALUES (${tokenHash}, ${ownerId}, NOW() + (${maxAgeSeconds} * INTERVAL '1 second'))
    RETURNING expires_at`;
  return { token, expiresAt: rows[0].expires_at as Date };
}

/** Resolve identity exclusively from the stored session; callers must never accept ownerId from a request. */
export async function getOwnerSession(token: string): Promise<{ ownerId: string; expiresAt: Date } | null> {
  let tokenHash: string;
  try { tokenHash = hashSessionToken(token); } catch { return null; }
  const sql = await ensureSessionTable();
  const rows = await sql`SELECT owner_id, expires_at FROM veer_owner_sessions
    WHERE token_hash = ${tokenHash} AND revoked_at IS NULL AND expires_at > NOW() LIMIT 1`;
  if (!rows.length) return null;
  return { ownerId: String(rows[0].owner_id), expiresAt: new Date(rows[0].expires_at as string) };
}

export async function revokeOwnerSession(token: string): Promise<void> {
  let tokenHash: string;
  try { tokenHash = hashSessionToken(token); } catch { return; }
  const sql = await ensureSessionTable();
  await sql`UPDATE veer_owner_sessions SET revoked_at = NOW()
    WHERE token_hash = ${tokenHash} AND revoked_at IS NULL`;
}

export const OWNER_SESSION_MAX_AGE_SECONDS = SESSION_MAX_AGE_SECONDS;
