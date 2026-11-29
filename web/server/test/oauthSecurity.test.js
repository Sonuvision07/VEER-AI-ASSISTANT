import test from "node:test";
import assert from "node:assert/strict";
import { createPkcePair, createOAuthState, verifyOAuthState } from "../dist/oauthSecurity.js";

const secret = "test-only-secret-that-is-at-least-32-characters";
test("PKCE produces a valid-length verifier and S256 challenge", () => {
  const pair = createPkcePair();
  assert.ok(pair.verifier.length >= 43 && pair.verifier.length <= 128);
  assert.notEqual(pair.verifier, pair.challenge);
  assert.equal(createPkcePair().verifier === pair.verifier, false);
});
test("OAuth state validates only for its originating session", () => {
  const state = createOAuthState("session-A", secret, 1000);
  assert.equal(verifyOAuthState(state, "session-A", secret, 1001), true);
  assert.equal(verifyOAuthState(state, "session-B", secret, 1001), false);
  assert.equal(verifyOAuthState(state, "session-A", "different-secret-that-is-32-characters", 1001), false);
});
test("OAuth state expires and rejects future timestamps or tampering", () => {
  const state = createOAuthState("session-A", secret, 1000);
  assert.equal(verifyOAuthState(state, "session-A", secret, 1601), false);
  assert.equal(verifyOAuthState(state, "session-A", secret, 999), false);
  assert.equal(verifyOAuthState(state + "x", "session-A", secret, 1001), false);
  assert.equal(verifyOAuthState("malformed", "session-A", secret, 1001), false);
});
test("state creation rejects weak configuration", () => {
  assert.throws(() => createOAuthState("session-A", "short", 1000));
});
