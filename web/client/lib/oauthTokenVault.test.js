import test from "node:test";
import assert from "node:assert/strict";
import { saveOAuthConnection, getOAuthConnectionTokens } from "./oauthTokenVault.js";

const base = {
  ownerId: "account:42",
  provider: "github",
  subject: "12345",
  tokens: { accessToken: "gho-secret-access-token", refreshToken: null },
  scopes: "read:user",
  encryptionSecret: "test-oauth-vault-secret-that-is-at-least-32-bytes",
};
function fakeSql() {
  const rows = new Map();
  const sql = async (parts, ...v) => {
    const q = parts.join(" ").replace(/\\s+/g, " ").trim().toUpperCase();
    if (q.startsWith("INSERT INTO VEER_OAUTH_CONNECTIONS")) {
      const [provider, subject, owner_id, token_ciphertext, token_iv, token_tag, scopes] = v;
      const key = provider + ":" + subject;
      if (!rows.has(key)) rows.set(key, { provider, subject, owner_id, token_ciphertext, token_iv, token_tag, scopes });
      return [];
    }
    if (q.startsWith("SELECT OWNER_ID FROM VEER_OAUTH_CONNECTIONS")) {
      const row = rows.get(v[0] + ":" + v[1]);
      return row ? [{ owner_id: row.owner_id }] : [];
    }
    if (q.startsWith("UPDATE VEER_OAUTH_CONNECTIONS SET")) {
      const row = rows.get(v[4] + ":" + v[5]);
      if (row && row.owner_id === v[6]) {
        row.token_ciphertext = v[0]; row.token_iv = v[1]; row.token_tag = v[2]; row.scopes = v[3];
      }
      return [];
    }
    if (q.startsWith("SELECT OWNER_ID, TOKEN_CIPHERTEXT")) {
      const row = rows.get(v[1] + ":" + v[2]);
      return row && row.owner_id === v[0] ? [row] : [];
    }
    return [];
  };
  sql.rows = rows;
  return sql;
}

test("tokens are encrypted at rest and decrypt only for their owner", async () => {
  const sql = fakeSql();
  await saveOAuthConnection({ sql, ...base });
  const stored = [...sql.rows.values()][0];
  assert.equal(JSON.stringify(stored).includes(base.tokens.accessToken), false);
  const tokens = await getOAuthConnectionTokens({ sql, ownerId: base.ownerId, provider: base.provider, subject: base.subject, encryptionSecret: base.encryptionSecret });
  assert.deepEqual(tokens, base.tokens);
  assert.equal(await getOAuthConnectionTokens({ sql, ownerId: "account:other", provider: base.provider, subject: base.subject, encryptionSecret: base.encryptionSecret }), null);
});

test("provider identity cannot be linked to a second owner", async () => {
  const sql = fakeSql();
  await saveOAuthConnection({ sql, ...base });
  await assert.rejects(saveOAuthConnection({ sql, ...base, ownerId: "account:other" }), /already_linked/);
});

test("authenticated owner, credentials and encryption secret are required", async () => {
  const sql = fakeSql();
  await assert.rejects(saveOAuthConnection({ sql, ...base, ownerId: "" }), /Verified signed-in owner/);
  await assert.rejects(saveOAuthConnection({ sql, ...base, encryptionSecret: "short" }), /32 bytes/);
});
