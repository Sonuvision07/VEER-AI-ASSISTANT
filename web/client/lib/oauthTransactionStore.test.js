import test from "node:test";
import assert from "node:assert/strict";
import { createOAuthTransaction, consumeOAuthTransaction } from "./oauthTransactionStore.js";

function fakeSql() {
  const rows = new Map();
  const sql = async (parts, ...values) => {
    const query = parts.join(" ").replace(/\\s+/g, " ").trim().toUpperCase();
    if (query.startsWith("INSERT INTO VEER_OAUTH_TRANSACTIONS")) {
      const [hash, owner, provider, redirect, ciphertext, iv, tag, expires] = values;
      if (!rows.has(hash)) rows.set(hash, {
        hash, owner, provider, redirect, verifier_ciphertext: ciphertext,
        verifier_iv: iv, verifier_tag: tag, expires, consumed: null,
      });
      return [];
    }
    if (query.startsWith("UPDATE VEER_OAUTH_TRANSACTIONS")) {
      const [consumedAt, hash, owner, provider, redirect, now] = values;
      const row = rows.get(hash);
      if (!row || row.owner !== owner || row.provider !== provider || row.redirect !== redirect ||
          row.consumed !== null || !(new Date(row.expires).getTime() > new Date(now).getTime())) return [];
      row.consumed = consumedAt;
      return [{
        verifier_ciphertext: row.verifier_ciphertext,
        verifier_iv: row.verifier_iv,
        verifier_tag: row.verifier_tag,
      }];
    }
    return [];
  };
  sql.rows = rows;
  return sql;
}

const base = {
  ownerId: "github:owner-9",
  provider: "github",
  redirectUri: "https://veer.example/api/auth/github/callback",
  stateSecret: "test-oauth-state-secret-long-enough-for-hmac-32bytes",
  encryptionSecret: "test-oauth-encryption-secret-long-enough-32-bytes",
  now: 1_800_000_000_000,
};

test("stores PKCE verifier encrypted and returns only S256 challenge", async () => {
  const sql = fakeSql();
  const transaction = await createOAuthTransaction({ sql, ...base });
  assert.match(transaction.codeChallenge, /^[A-Za-z0-9_-]{43}$/);
  assert.equal(transaction.codeChallengeMethod, "S256");
  assert.equal(sql.rows.size, 1);
  const stored = [...sql.rows.values()][0];
  assert.ok(stored.verifier_ciphertext);
  assert.ok(stored.verifier_iv);
  assert.ok(stored.verifier_tag);
  assert.equal(JSON.stringify(stored).includes(transaction.codeChallenge), false);
  const consumed = await consumeOAuthTransaction({
    sql, state: transaction.state, ...base, now: base.now + 1000,
  });
  assert.equal(consumed.ok, true);
  assert.match(consumed.codeVerifier, /^[A-Za-z0-9_-]{43}$/);
  assert.notEqual(consumed.codeVerifier, transaction.codeChallenge);
});

test("transaction is bound to owner and can only be consumed once", async () => {
  const sql = fakeSql();
  const transaction = await createOAuthTransaction({ sql, ...base });
  const wrongOwner = await consumeOAuthTransaction({
    sql, state: transaction.state, ...base, ownerId: "github:other", now: base.now + 1,
  });
  assert.equal(wrongOwner.ok, false);
  const first = await consumeOAuthTransaction({ sql, state: transaction.state, ...base, now: base.now + 2 });
  assert.equal(first.ok, true);
  const replay = await consumeOAuthTransaction({ sql, state: transaction.state, ...base, now: base.now + 3 });
  assert.deepEqual(replay, { ok: false, error: "transaction_missing_expired_or_replayed" });
});

test("expired transaction is rejected", async () => {
  const sql = fakeSql();
  const transaction = await createOAuthTransaction({ sql, ...base });
  const result = await consumeOAuthTransaction({
    sql, state: transaction.state, ...base, now: base.now + 600_001,
  });
  assert.equal(result.ok, false);
});

test("owner identity and encryption secret are required", async () => {
  const sql = fakeSql();
  await assert.rejects(createOAuthTransaction({ sql, ...base, ownerId: "" }), /authenticated owner/);
  await assert.rejects(createOAuthTransaction({ sql, ...base, encryptionSecret: "short" }), /at least 32 bytes/);
});


test("tampered encrypted verifier fails closed and cannot be replayed", async () => {
  const sql = fakeSql();
  const transaction = await createOAuthTransaction({ sql, ...base });
  const stored = [...sql.rows.values()][0];
  stored.verifier_ciphertext = stored.verifier_ciphertext.slice(0, -1) +
    (stored.verifier_ciphertext.endsWith("A") ? "B" : "A");
  const result = await consumeOAuthTransaction({
    sql, state: transaction.state, ...base, now: base.now + 1,
  });
  assert.equal(result.ok, false);
  assert.equal(result.error, "pkce_verifier_decryption_failed");
  const replay = await consumeOAuthTransaction({
    sql, state: transaction.state, ...base, now: base.now + 2,
  });
  assert.equal(replay.ok, false);
});
