import test from "node:test";
import assert from "node:assert/strict";
import {
  createPasswordVerifier, verifyPassword, createSessionToken, hashSessionToken,
  readCookie, sessionCookie, clearSessionCookie, isAllowedOrigin, OWNER_SESSION_MAX_AGE_SECONDS
} from "../dist/auth.js";

test("password verifier uses salted scrypt and verifies only the matching password", async () => {
  const verifier = await createPasswordVerifier("correct horse battery staple");
  assert.match(verifier, /^scrypt\$[a-f0-9]{32}\$[a-f0-9]{128}$/);
  assert.equal(await verifyPassword("correct horse battery staple", verifier), true);
  assert.equal(await verifyPassword("incorrect password", verifier), false);
  assert.equal(await verifyPassword("anything", "invalid"), false);
});

test("password verifier rejects weak or oversized passwords", async () => {
  await assert.rejects(createPasswordVerifier("short"), /12 to 1024/);
  await assert.rejects(createPasswordVerifier("x".repeat(1025)), /12 to 1024/);
});

test("session tokens are random, url-safe, and stored as hashes", () => {
  const first = createSessionToken();
  const second = createSessionToken();
  assert.match(first, /^[A-Za-z0-9_-]{40,60}$/);
  assert.notEqual(first, second);
  assert.match(hashSessionToken(first), /^[a-f0-9]{64}$/);
  assert.notEqual(hashSessionToken(first), first);
  assert.throws(() => hashSessionToken("bad"));
});

test("cookie helpers enforce HttpOnly, SameSite Strict, Secure, and bounded lifetime", () => {
  const token = createSessionToken();
  const cookie = sessionCookie(token, true);
  assert.match(cookie, /HttpOnly/);
  assert.match(cookie, /SameSite=Strict/);
  assert.match(cookie, /Secure/);
  assert.match(clearSessionCookie(false), /Max-Age=0/);
  assert.throws(() => sessionCookie(token, false, OWNER_SESSION_MAX_AGE_SECONDS + 1));
});

test("cookie parser extracts only a valid session token", () => {
  const token = createSessionToken();
  assert.equal(readCookie(`theme=dark; veer_session=${token}`, "veer_session"), token);
  assert.equal(readCookie("veer_session=not-a-token", "veer_session"), null);
  assert.equal(readCookie(undefined, "veer_session"), null);
});

test("origin validation requires exact origin match and secure transport outside localhost", () => {
  assert.equal(isAllowedOrigin("https://app.example.com", "https://app.example.com"), true);
  assert.equal(isAllowedOrigin("https://evil.example", "https://app.example.com"), false);
  assert.equal(isAllowedOrigin("http://app.example.com", "https://app.example.com"), false);
  assert.equal(isAllowedOrigin("http://localhost:5173", "http://localhost:5173"), true);
  assert.equal(isAllowedOrigin(undefined, "https://app.example.com"), false);
});
