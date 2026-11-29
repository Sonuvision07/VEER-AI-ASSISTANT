import test from "node:test";
import assert from "node:assert/strict";
import { sessionExpiry, OWNER_SESSION_MAX_AGE_SECONDS } from "../dist/sessionStore.js";

test("owner session expiry is bounded to seven days", () => {
  const now = 1_800_000_000_000;
  assert.equal(sessionExpiry(now).getTime(), now + 7 * 24 * 60 * 60 * 1000);
  assert.equal(OWNER_SESSION_MAX_AGE_SECONDS, 7 * 24 * 60 * 60);
});
