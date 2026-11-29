import { createHash, randomBytes } from "node:crypto";

const SESSION_TTL_MS = 7 * 24 * 60 * 60 * 1000;
const OWNER_ID = /^[A-Za-z0-9._:@-]{1,128}$/;
const TOKEN = /^[A-Za-z0-9_-]{40,128}$/;
const SESSION_COOKIE = "__Host-veer_session";
const CSRF_COOKIE = "__Host-veer_csrf";

function hash(value) {
  return createHash("sha256").update(value, "utf8").digest("hex");
}
function requireOwner(ownerId) {
  if (typeof ownerId !== "string" || !OWNER_ID.test(ownerId)) {
    throw new TypeError("A verified authenticated owner ID is required");
  }
  return ownerId;
}
function requireSql(sql) {
  if (typeof sql !== "function") throw new TypeError("A database SQL client is required");
  return sql;
}

export async function ensureSessionSchema(sql) {
  requireSql(sql);
  await sql`CREATE TABLE IF NOT EXISTS veer_user_sessions (
    session_hash CHAR(64) PRIMARY KEY,
    owner_id TEXT NOT NULL,
    csrf_hash CHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
  )`;
  await sql`CREATE INDEX IF NOT EXISTS veer_user_sessions_owner_idx ON veer_user_sessions(owner_id, expires_at)`;
}

/**
 * Create a session only after an upstream identity provider has been verified.
 * Callers must derive ownerId from the verified provider identity, never request input.
 * Raw session and CSRF tokens are returned once; only hashes are persisted.
 */
export async function createUserSession({ sql, ownerId, now = Date.now(), ttlMs = SESSION_TTL_MS }) {
  const owner = requireOwner(ownerId);
  requireSql(sql);
  if (!Number.isSafeInteger(now) || !Number.isSafeInteger(ttlMs) || ttlMs < 60_000 || ttlMs > SESSION_TTL_MS) {
    throw new TypeError("Invalid session lifetime");
  }
  await ensureSessionSchema(sql);
  const sessionToken = randomBytes(32).toString("base64url");
  const csrfToken = randomBytes(32).toString("base64url");
  const expiresAt = new Date(now + ttlMs).toISOString();
  await sql`INSERT INTO veer_user_sessions (session_hash, owner_id, csrf_hash, expires_at)
    VALUES (${hash(sessionToken)}, ${owner}, ${hash(csrfToken)}, ${expiresAt})`;
  return { sessionToken, csrfToken, expiresAt };
}

export async function getUserSession({ sql, sessionToken, now = Date.now() }) {
  requireSql(sql);
  if (typeof sessionToken !== "string" || !TOKEN.test(sessionToken) || !Number.isSafeInteger(now)) return null;
  await ensureSessionSchema(sql);
  const rows = await sql`SELECT owner_id, expires_at FROM veer_user_sessions
    WHERE session_hash = ${hash(sessionToken)} AND revoked_at IS NULL
      AND expires_at > ${new Date(now).toISOString()} LIMIT 1`;
  if (!rows?.length) return null;
  return { ownerId: rows[0].owner_id, expiresAt: new Date(rows[0].expires_at).toISOString() };
}

export async function revokeUserSession({ sql, sessionToken, now = Date.now() }) {
  requireSql(sql);
  if (typeof sessionToken !== "string" || !TOKEN.test(sessionToken) || !Number.isSafeInteger(now)) return false;
  await ensureSessionSchema(sql);
  const rows = await sql`UPDATE veer_user_sessions SET revoked_at = ${new Date(now).toISOString()}
    WHERE session_hash = ${hash(sessionToken)} AND revoked_at IS NULL RETURNING session_hash`;
  return Boolean(rows?.length);
}

/** SameSite=Lax plus __Host- cookies; session cookie is HttpOnly, CSRF cookie is readable. */
export function buildSessionCookies({ sessionToken, csrfToken, maxAgeSeconds = 604800 }) {
  if (typeof sessionToken !== "string" || !TOKEN.test(sessionToken) ||
      typeof csrfToken !== "string" || !TOKEN.test(csrfToken) ||
      !Number.isSafeInteger(maxAgeSeconds) || maxAgeSeconds < 0 || maxAgeSeconds > 604800) {
    throw new TypeError("Invalid session cookie values");
  }
  const common = `Path=/; Secure; SameSite=Lax; Max-Age=${maxAgeSeconds}`;
  return [
    `${SESSION_COOKIE}=${sessionToken}; HttpOnly; ${common}`,
    `${CSRF_COOKIE}=${csrfToken}; ${common}`,
  ];
}

export function clearSessionCookies() {
  return [
    `${SESSION_COOKIE}=; Path=/; Secure; HttpOnly; SameSite=Lax; Max-Age=0`,
    `${CSRF_COOKIE}=; Path=/; Secure; SameSite=Lax; Max-Age=0`,
  ];
}

export function parseCookies(header = "") {
  const result = Object.create(null);
  if (typeof header !== "string" || header.length > 8192) return result;
  for (const part of header.split(";")) {
    const index = part.indexOf("=");
    if (index <= 0) continue;
    const name = part.slice(0, index).trim();
    const value = part.slice(index + 1).trim();
    if (/^[A-Za-z0-9_-]{1,128}$/.test(name) && !(name in result)) result[name] = value;
  }
  return result;
}

/** Require exact same-origin and a matching CSRF cookie/header backed by the DB hash. */
export async function verifySessionCsrf({ sql, sessionToken, csrfCookie, csrfHeader, origin, expectedOrigin }) {
  let canonicalOrigin;
  try {
    const parsed = new URL(expectedOrigin);
    if (parsed.protocol !== "https:" || parsed.origin !== expectedOrigin ||
        parsed.username || parsed.password) return false;
    canonicalOrigin = parsed.origin;
  } catch {
    return false;
  }
  if (origin !== canonicalOrigin || typeof sessionToken !== "string" || !TOKEN.test(sessionToken) ||
      typeof csrfCookie !== "string" || typeof csrfHeader !== "string" ||
      csrfCookie !== csrfHeader || !TOKEN.test(csrfHeader)) return false;
  requireSql(sql);
  await ensureSessionSchema(sql);
  const rows = await sql`SELECT session_hash FROM veer_user_sessions
    WHERE session_hash = ${hash(sessionToken)} AND csrf_hash = ${hash(csrfHeader)}
      AND revoked_at IS NULL AND expires_at > NOW() LIMIT 1`;
  return Boolean(rows?.length);
}
