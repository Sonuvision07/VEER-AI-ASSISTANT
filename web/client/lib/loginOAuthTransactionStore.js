import { createCipheriv, createDecipheriv, createHash, randomBytes } from "node:crypto";
import { createOAuthState, verifyOAuthState, createPkcePair } from "./oauthSecurity.js";

const TTL_MS = 10 * 60 * 1000;
const PROVIDERS = new Set(["github", "google"]);
const digest = value => createHash("sha256").update(value, "utf8").digest("hex");
function keyFrom(secret) {
  if (typeof secret !== "string" || Buffer.byteLength(secret, "utf8") < 32) throw new TypeError("Login transaction encryption secret must contain at least 32 bytes");
  return createHash("sha256").update(secret, "utf8").digest();
}
function encrypt(value, secret) {
  const iv = randomBytes(12), cipher = createCipheriv("aes-256-gcm", keyFrom(secret), iv);
  const ciphertext = Buffer.concat([cipher.update(value, "utf8"), cipher.final()]);
  return { ciphertext: ciphertext.toString("base64url"), iv: iv.toString("base64url"), tag: cipher.getAuthTag().toString("base64url") };
}
function decrypt(row, secret) {
  const decipher = createDecipheriv("aes-256-gcm", keyFrom(secret), Buffer.from(row.verifier_iv, "base64url"));
  decipher.setAuthTag(Buffer.from(row.verifier_tag, "base64url"));
  return Buffer.concat([decipher.update(Buffer.from(row.verifier_ciphertext, "base64url")), decipher.final()]).toString("utf8");
}
export async function ensureLoginOAuthSchema(sql) {
  if (typeof sql !== "function") throw new TypeError("A database SQL client is required");
  await sql`CREATE TABLE IF NOT EXISTS veer_login_oauth_transactions (
    state_hash CHAR(64) PRIMARY KEY,
    provider TEXT NOT NULL,
    redirect_uri TEXT NOT NULL,
    browser_nonce_hash CHAR(64) NOT NULL,
    verifier_ciphertext TEXT NOT NULL,
    verifier_iv TEXT NOT NULL,
    verifier_tag TEXT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
  )`;
  await sql`CREATE INDEX IF NOT EXISTS veer_login_oauth_expiry_idx ON veer_login_oauth_transactions(expires_at)`;
}
export async function createLoginOAuthTransaction({sql,provider,redirectUri,stateSecret,encryptionSecret,now=Date.now()}) {
  if (!PROVIDERS.has(provider)) throw new TypeError("Unsupported login provider");
  if (!Number.isSafeInteger(now)) throw new TypeError("Invalid transaction timestamp");
  const state=createOAuthState({provider,redirectUri,secret:stateSecret,now,ttlMs:TTL_MS});
  const pkce=createPkcePair(), browserNonce=randomBytes(32).toString("base64url"), encrypted=encrypt(pkce.verifier,encryptionSecret);
  const expiresAt=new Date(now+TTL_MS).toISOString();
  await ensureLoginOAuthSchema(sql);
  await sql`INSERT INTO veer_login_oauth_transactions
    (state_hash,provider,redirect_uri,browser_nonce_hash,verifier_ciphertext,verifier_iv,verifier_tag,expires_at)
    VALUES (${digest(state)},${provider},${redirectUri},${digest(browserNonce)},${encrypted.ciphertext},${encrypted.iv},${encrypted.tag},${expiresAt})`;
  return {state,codeChallenge:pkce.challenge,browserNonce,expiresAt};
}
export async function consumeLoginOAuthTransaction({sql,state,provider,redirectUri,browserNonce,stateSecret,encryptionSecret,now=Date.now()}) {
  if (!PROVIDERS.has(provider) || typeof browserNonce!=="string" || !/^[A-Za-z0-9_-]{40,128}$/.test(browserNonce)) return {ok:false,error:"invalid_login_transaction"};
  const verified=verifyOAuthState(state,{secret:stateSecret,provider,redirectUri,now,maxAgeMs:TTL_MS});
  if (!verified.ok) return {ok:false,error:verified.error};
  await ensureLoginOAuthSchema(sql);
  const rows=await sql`UPDATE veer_login_oauth_transactions SET consumed_at=${new Date(now).toISOString()}
    WHERE state_hash=${digest(state)} AND provider=${provider} AND redirect_uri=${redirectUri}
      AND browser_nonce_hash=${digest(browserNonce)} AND consumed_at IS NULL
      AND expires_at>${new Date(now).toISOString()}
    RETURNING verifier_ciphertext,verifier_iv,verifier_tag`;
  if (!rows?.length) return {ok:false,error:"login_transaction_missing_expired_or_replayed"};
  try {
    const codeVerifier=decrypt(rows[0],encryptionSecret);
    if (!/^[A-Za-z0-9_-]{43,128}$/.test(codeVerifier)) return {ok:false,error:"invalid_pkce_verifier"};
    return {ok:true,codeVerifier};
  } catch { return {ok:false,error:"pkce_verifier_decryption_failed"}; }
}
