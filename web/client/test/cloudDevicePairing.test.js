import test from "node:test";
import assert from "node:assert/strict";
import { createPairingCode, createDeviceToken, hashCredential, normalizeDeviceName, validatePairingCode } from "../lib/cloudDevicePairing.js";
test("pairing codes and device tokens are random URL-safe credentials", () => {
  const code = createPairingCode(), token = createDeviceToken();
  assert.match(code, /^[A-Za-z0-9_-]{10,16}$/);
  assert.match(token, /^[A-Za-z0-9_-]{40,50}$/);
  assert.notEqual(code, createPairingCode()); assert.notEqual(token, createDeviceToken());
});
test("credentials are stored as deterministic SHA-256 hashes", () => {
  const secret = createDeviceToken(), hash = hashCredential(secret);
  assert.match(hash, /^[a-f0-9]{64}$/); assert.notEqual(hash, secret); assert.equal(hashCredential(secret), hash);
});
test("pairing code and device name inputs are validated", () => {
  assert.throws(() => validatePairingCode("123456"), /Invalid or expired/);
  assert.throws(() => validatePairingCode({}), /Invalid or expired/);
  assert.equal(normalizeDeviceName("  VEER Android  "), "VEER Android");
  assert.equal(normalizeDeviceName("VEER\\u0000Android"), "VEERAndroid");
  assert.throws(() => normalizeDeviceName("  "), /required/);
  assert.equal(normalizeDeviceName("x".repeat(80)).length, 48);
});