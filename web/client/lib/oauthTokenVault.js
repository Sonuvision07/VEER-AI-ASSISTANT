import { createCipheriv, createDecipheriv, createHash, randomBytes } from "node:crypto";

const OWNER = /^[A-Za-z0-9._:@-]{1,128}$/;
const PROVIDER = /^[a-z][a-z0-9-]{1,40}$/;

function keyFrom(secret) {
  if (typeof secret !== "string" || Buffer.byteLength(secret, "utf8") < 32) {
    throw new TypeError("OAuth vault encryption secret must contain at least 32 bytes");
  }
  return createHash("sha256").update(secret, "utf8").digest();
}
function aadFor({ ownerId, provider, subject }) {
  return Buffer.from([ownerId, provider, subject].join("\n"), "utf8");
}
function encrypt(value, secret, aad) {
  const iv = randomBytes(12);
  const cipher = createCipheriv("aes-256-gcm", keyFrom(secret), iv);
  cipher.setAAD(aad);
  const ciphertext = Buffer.concat([cipher.update(JSON.stringify(value), "utf8"), cipher.final()]);
  return {
    ciphertext: ciphertext.toString("base64url"),
    iv: iv.toString("base64url"),
    tag: cipher.getAuthTag().toString("base64url"),
  };
}
function decrypt(row, secret, aad) {
  const decipher = createDecipheriv("aes-256-gcm", keyFrom(secret), Buffer.from(row.token_iv, "base64url"));
  decipher.setAAD(aad);
  decipher.setAuthTag(Buffer.from(row.token_tag, "base64url"));
  return JSON.parse(Buffer.concat([
    decipher.update(Buffer.from(row.token_ciphertext, "base64url")),
    decipher.final(),
  ]).toString("utf8"));
}
function validate({ ownerId, provider, subject, tokens }) {
  if (typeof ownerId !== "string" || !OWNER.test(ownerId)) throw new TypeError("Verified signed-in owner is required");
  if (typeof provider !== "string" || !PROVIDER.test(provider)) throw new TypeError("Invalid OAuth provider");
  if (typeof subject !== "string" || !/^[A-Za-z0-9._:-]{1,255}$/.test(subject)) throw new TypeError("Invalid provider subject");
  if (!tokens || typeof tokens !== "object" || typeof tokens.accessToken !== "string" || !tokens.accessToken) {
    throw new TypeError("Provider access token is required");
  }
  if (tokens.refreshToken !== undefined && tokens.refreshToken !== null && typeof tokens.refreshToken !== "string") {
    throw new TypeError("Invalid provider refresh token");
  }
}

export async function ensureOAuthVaultSchema(sql) {
  if (typeof sql !== "function") throw new TypeError("A database SQL client is required");
  await sql`CREATE TABLE IF NOT EXISTS veer_oauth_connections (
    provider TEXT NOT NULL,
    provider_subject TEXT NOT NULL,
    owner_id TEXT NOT NULL,
    token_ciphertext TEXT NOT NULL,
    token_iv TEXT NOT NULL,
    token_tag TEXT NOT NULL,
    scopes TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (provider, provider_subject)
  )`;
  await sql`CREATE INDEX IF NOT EXISTS veer_oauth_connections_owner_idx ON veer_oauth_connections(owner_id, provider)`;
}

/** Store provider credentials encrypted at rest; provider identity is unique and cannot be claimed by another owner. */
export async function saveOAuthConnection({ sql, ownerId, provider, subject, tokens, scopes = "", encryptionSecret }) {
  validate({ ownerId, provider, subject, tokens });
  if (typeof scopes !== "string" || scopes.length > 2048) throw new TypeError("Invalid OAuth scopes");
  const aad = aadFor({ ownerId, provider, subject });
  const sealed = encrypt({ accessToken: tokens.accessToken, refreshToken: tokens.refreshToken ?? null }, encryptionSecret, aad);
  await ensureOAuthVaultSchema(sql);
  await sql`INSERT INTO veer_oauth_connections
    (provider, provider_subject, owner_id, token_ciphertext, token_iv, token_tag, scopes)
    VALUES (${provider}, ${subject}, ${ownerId}, ${sealed.ciphertext}, ${sealed.iv}, ${sealed.tag}, ${scopes})
    ON CONFLICT (provider, provider_subject) DO NOTHING`;
  const rows = await sql`SELECT owner_id FROM veer_oauth_connections
    WHERE provider = ${provider} AND provider_subject = ${subject} LIMIT 1`;
  if (!rows?.length || rows[0].owner_id !== ownerId) throw new Error("oauth_identity_already_linked");
  await sql`UPDATE veer_oauth_connections SET token_ciphertext = ${sealed.ciphertext},
    token_iv = ${sealed.iv}, token_tag = ${sealed.tag}, scopes = ${scopes}, updated_at = NOW()
    WHERE provider = ${provider} AND provider_subject = ${subject} AND owner_id = ${ownerId}`;
  return { provider, subject, ownerId, scopes };
}

/** Decrypt credentials only inside trusted server code after checking the signed-in owner. */
export async function getOAuthConnectionTokens({ sql, ownerId, provider, subject, encryptionSecret }) {
  if (typeof ownerId !== "string" || !OWNER.test(ownerId)) throw new TypeError("Verified signed-in owner is required");
  if (typeof provider !== "string" || !PROVIDER.test(provider) ||
      typeof subject !== "string" || !/^[A-Za-z0-9._:-]{1,255}$/.test(subject)) return null;
  await ensureOAuthVaultSchema(sql);
  const rows = await sql`SELECT owner_id, token_ciphertext, token_iv, token_tag FROM veer_oauth_connections
    WHERE owner_id = ${ownerId} AND provider = ${provider} AND provider_subject = ${subject} LIMIT 1`;
  if (!rows?.length) return null;
  return decrypt(rows[0], encryptionSecret, aadFor({ ownerId, provider, subject }));
}
