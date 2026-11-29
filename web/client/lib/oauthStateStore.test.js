import test from "node:test";
import assert from "node:assert/strict";
import { issueOAuthState, consumeOAuthState } from "./oauthStateStore.js";

function fakeSql() {
  const rows = new Map();
  const sql = async (parts, ...values) => {
    const statement = parts.join(" ").replace(/\s+/g, " ").trim().toUpperCase();
    if (statement.startsWith("INSERT INTO VEER_OAUTH_STATES")) {
      const [hash, owner, provider, redirect, expires] = values;
      if (!rows.has(hash)) rows.set(hash, { hash, owner, provider, redirect, expires, consumed: null });
      return [];
    }
    if (statement.startsWith("UPDATE VEER_OAUTH_STATES")) {
      const [consumedAt, hash, owner, provider, redirect, now] = values;
      const row = rows.get(hash);
      if (!row || row.owner !== owner || row.provider !== provider || row.redirect !== redirect ||
          row.consumed !== null || !(new Date(row.expires).getTime() > new Date(now).getTime())) return [];
      row.consumed = consumedAt;
      return [{ state_hash: hash }];
    }
    return [];
  };
  sql.rows = rows;
  return sql;
}

const base = {
  ownerId: "owner-123",
  provider: "github",
  redirectUri: "https://veer.example/api/auth/github/callback",
  secret: "test-only-oauth-state-secret-with-more-than-32-bytes",
  now: 1_800_000_000_000,
};

test("issued OAuth state is stored hashed and can be consumed once", async () => {
  const sql = fakeSql();
  const { state, expiresAt } = await issueOAuthState({ sql, ...base });
  assert.ok(expiresAt);
  assert.equal(sql.rows.size, 1);
  assert.equal([...sql.rows.keys()][0].includes(state), false);
  const first = await consumeOAuthState({ sql, state, ...base, now: base.now + 1000 });
  assert.equal(first.ok, true);
  const replay = await consumeOAuthState({ sql, state, ...base, now: base.now + 2000 });
  assert.equal(replay.ok, false);
  assert.equal(replay.error, "state_missing_expired_or_replayed");
});

test("state cannot be consumed by another owner or provider", async () => {
  const sql = fakeSql();
  const { state } = await issueOAuthState({ sql, ...base });
  const wrongOwner = await consumeOAuthState({ sql, state, ...base, ownerId: "owner-456", now: base.now + 1 });
  assert.equal(wrongOwner.ok, false);
  const wrongProvider = await consumeOAuthState({ sql, state, ...base, provider: "google", now: base.now + 1 });
  assert.equal(wrongProvider.ok, false);
  const correct = await consumeOAuthState({ sql, state, ...base, now: base.now + 1 });
  assert.equal(correct.ok, true);
});

test("expired state is rejected and is never marked consumed", async () => {
  const sql = fakeSql();
  const { state } = await issueOAuthState({ sql, ...base });
  const result = await consumeOAuthState({ sql, state, ...base, now: base.now + 600_001 });
  assert.equal(result.ok, false);
  assert.equal([...sql.rows.values()][0].consumed, null);
});

test("owner identity is mandatory for issuing and consuming", async () => {
  const sql = fakeSql();
  await assert.rejects(issueOAuthState({ sql, ...base, ownerId: "" }), /authenticated owner/);
  await assert.rejects(consumeOAuthState({ sql, state: "invalid", ...base, ownerId: "" }), /authenticated owner/);
});
