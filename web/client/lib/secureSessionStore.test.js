import test from "node:test";
import assert from "node:assert/strict";
import {
  createUserSession, getUserSession, revokeUserSession,
  buildSessionCookies, clearSessionCookies, parseCookies, verifySessionCsrf,
} from "./secureSessionStore.js";

function fakeSql() {
  const sessions = new Map();
  const sql = async (parts, ...values) => {
    const query = parts.join(" ").replace(/\\s+/g, " ").trim().toUpperCase();
    if (query.startsWith("INSERT INTO VEER_USER_SESSIONS")) {
      const [sessionHash, ownerId, csrfHash, expiresAt] = values;
      sessions.set(sessionHash, { ownerId, csrfHash, expiresAt, revokedAt: null });
      return [];
    }
    if (query.startsWith("SELECT OWNER_ID")) {
      const [sessionHash, now] = values;
      const row = sessions.get(sessionHash);
      return row && !row.revokedAt && new Date(row.expiresAt) > new Date(now)
        ? [{ owner_id: row.ownerId, expires_at: row.expiresAt }] : [];
    }
    if (query.startsWith("UPDATE VEER_USER_SESSIONS")) {
      const [revokedAt, sessionHash] = values;
      const row = sessions.get(sessionHash);
      if (!row || row.revokedAt) return [];
      row.revokedAt = revokedAt;
      return [{ session_hash: sessionHash }];
    }
    if (query.startsWith("SELECT SESSION_HASH")) {
      const [sessionHash, csrfHash] = values;
      const row = [...sessions.entries()].find(([key]) => key === sessionHash)?.[1];
      return row && !row.revokedAt && row.csrfHash === csrfHash ? [{ session_hash: sessionHash }] : [];
    }
    return [];
  };
  sql.sessions = sessions;
  return sql;
}

const NOW = 1_800_000_000_000;

test("creates opaque session and persists only token hashes", async () => {
  const sql = fakeSql();
  const session = await createUserSession({ sql, ownerId: "github:12345", now: NOW });
  assert.equal(session.sessionToken.length >= 40, true);
  assert.equal(session.csrfToken.length >= 40, true);
  assert.equal(sql.sessions.size, 1);
  const stored = [...sql.sessions.entries()][0];
  assert.notEqual(stored[0], session.sessionToken);
  assert.notEqual(stored[1].csrfHash, session.csrfToken);
  assert.deepEqual(await getUserSession({ sql, sessionToken: session.sessionToken, now: NOW + 1 }),
    { ownerId: "github:12345", expiresAt: session.expiresAt });
});

test("rejects missing owner and expired or revoked sessions", async () => {
  const sql = fakeSql();
  await assert.rejects(createUserSession({ sql, ownerId: "" }), /verified authenticated owner/);
  const session = await createUserSession({ sql, ownerId: "google:42", now: NOW, ttlMs: 60_000 });
  assert.equal(await getUserSession({ sql, sessionToken: session.sessionToken, now: NOW + 60_001 }), null);
  assert.equal(await revokeUserSession({ sql, sessionToken: session.sessionToken, now: NOW + 1 }), true);
  assert.equal(await getUserSession({ sql, sessionToken: session.sessionToken, now: NOW + 2 }), null);
  assert.equal(await revokeUserSession({ sql, sessionToken: session.sessionToken, now: NOW + 3 }), false);
});

test("session cookies use secure host-only attributes", () => {
  const token = "A".repeat(43);
  const cookies = buildSessionCookies({ sessionToken: token, csrfToken: token });
  assert.match(cookies[0], /^__Host-veer_session=/);
  assert.match(cookies[0], /HttpOnly/);
  assert.match(cookies[0], /Secure/);
  assert.match(cookies[0], /SameSite=Lax/);
  assert.doesNotMatch(cookies[1], /HttpOnly/);
  assert.match(clearSessionCookies()[0], /Max-Age=0/);
});

test("parses cookies safely and ignores malformed headers", () => {
  assert.deepEqual({ ...parseCookies("__Host-veer_session=abc; __Host-veer_csrf=xyz") },
    { "__Host-veer_session": "abc", "__Host-veer_csrf": "xyz" });
  assert.deepEqual({ ...parseCookies("x".repeat(9000)) }, {});
});

test("CSRF validation requires exact origin, cookie/header match and persisted token", async () => {
  const sql = fakeSql();
  const session = await createUserSession({ sql, ownerId: "github:77", now: NOW });
  const hash = (await import("node:crypto")).createHash;
  const sessionHash = hash("sha256").update(session.sessionToken).digest("hex");
  const csrfHash = hash("sha256").update(session.csrfToken).digest("hex");
  sql.sessions.set(sessionHash, {
    ownerId: "github:77", csrfHash, expiresAt: new Date(NOW + 86400000).toISOString(), revokedAt: null,
  });
  assert.equal(await verifySessionCsrf({
    sql, sessionToken: session.sessionToken, csrfCookie: session.csrfToken,
    csrfHeader: session.csrfToken, origin: "https://veer.example", expectedOrigin: "https://veer.example",
  }), true);
  assert.equal(await verifySessionCsrf({
    sql, sessionToken: session.sessionToken, csrfCookie: session.csrfToken,
    csrfHeader: "B".repeat(43), origin: "https://evil.example", expectedOrigin: "https://veer.example",
  }), false);
});


test("CSRF validation rejects malformed session tokens and non-canonical origins", async () => {
  const sql = fakeSql();
  const session = await createUserSession({ sql, ownerId: "github:88", now: NOW });
  const valid = {
    sql, sessionToken: session.sessionToken, csrfCookie: session.csrfToken,
    csrfHeader: session.csrfToken, origin: "https://veer.example", expectedOrigin: "https://veer.example",
  };
  assert.equal(await verifySessionCsrf({ ...valid, sessionToken: "bad" }), false);
  assert.equal(await verifySessionCsrf({ ...valid, expectedOrigin: "https://veer.example/" }), false);
  assert.equal(await verifySessionCsrf({ ...valid, expectedOrigin: "http://veer.example" }), false);
  assert.equal(await verifySessionCsrf({ ...valid, expectedOrigin: "https://user:pass@veer.example" }), false);
});
