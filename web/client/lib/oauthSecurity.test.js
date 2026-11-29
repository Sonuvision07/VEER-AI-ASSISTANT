import test from "node:test";
import assert from "node:assert/strict";
import { createOAuthState, verifyOAuthState, createPkcePair } from "./oauthSecurity.js";

const secret = "test-only-oauth-state-secret-with-more-than-32-bytes";
const context = { provider: "github", redirectUri: "https://veer.example/api/auth/github/callback", secret, now: 1_800_000_000_000 };

test("signed OAuth state validates for its intended provider and callback", () => {
  const state = createOAuthState(context);
  const result = verifyOAuthState(state, { ...context, now: context.now + 1000 });
  assert.equal(result.ok, true);
  assert.equal(result.provider, "github");
  assert.equal(result.redirectUri, context.redirectUri);
  assert.equal(typeof result.nonce, "string");
});

test("OAuth state rejects tampering, wrong provider and wrong callback", () => {
  const state = createOAuthState(context);
  assert.equal(verifyOAuthState(state + "x", context).ok, false);
  assert.equal(verifyOAuthState(state, { ...context, provider: "google" }).ok, false);
  assert.equal(verifyOAuthState(state, { ...context, redirectUri: "https://evil.example/callback" }).ok, false);
});

test("OAuth state rejects expiry, future timestamps and weak secrets", () => {
  const state = createOAuthState(context);
  assert.equal(verifyOAuthState(state, { ...context, now: context.now + 600_001 }).ok, false);
  assert.equal(verifyOAuthState(state, { ...context, now: context.now - 1 }).ok, false);
  assert.throws(() => createOAuthState({ ...context, secret: "short" }), /32 bytes/);
});

test("OAuth state only permits HTTPS callbacks and bounded lifetimes", () => {
  assert.throws(() => createOAuthState({ ...context, redirectUri: "http://localhost/callback" }), /HTTPS/);
  assert.throws(() => createOAuthState({ ...context, ttlMs: 60_000_000 }), /lifetime/);
});

test("PKCE pair uses S256 and produces URL-safe verifier and challenge", () => {
  const pair = createPkcePair();
  assert.equal(pair.method, "S256");
  assert.match(pair.verifier, /^[A-Za-z0-9_-]+$/);
  assert.match(pair.challenge, /^[A-Za-z0-9_-]+$/);
  assert.notEqual(pair.verifier, pair.challenge);
});
