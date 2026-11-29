import test from "node:test";
import assert from "node:assert/strict";
import { createSessionToken } from "../dist/auth.js";
import { resolveOwnerContext } from "../dist/ownerContext.js";

test("owner context resolves identity only through a valid session cookie", async () => {
  const token = createSessionToken();
  let lookedUp = "";
  const context = await resolveOwnerContext(
    `theme=dark; veer_session=${token}`,
    async (received) => {
      lookedUp = received;
      return { ownerId: "owner-123", expiresAt: new Date(2_000_000_000_000) };
    },
    1_900_000_000_000
  );
  assert.equal(lookedUp, token);
  assert.deepEqual(context, { ownerId: "owner-123", expiresAt: new Date(2_000_000_000_000) });
});

test("owner context does not query session storage for a missing or malformed cookie", async () => {
  let calls = 0;
  const lookup = async () => { calls++; return null; };
  assert.equal(await resolveOwnerContext(undefined, lookup), null);
  assert.equal(await resolveOwnerContext("veer_session=bad", lookup), null);
  assert.equal(calls, 0);
});

test("owner context rejects expired, invalid, or empty server session identities", async () => {
  const token = createSessionToken();
  const cookie = `veer_session=${token}`;
  assert.equal(await resolveOwnerContext(cookie, async () => ({
    ownerId: "owner-123", expiresAt: new Date(1_000)
  }), 1_000), null);
  assert.equal(await resolveOwnerContext(cookie, async () => ({
    ownerId: " ", expiresAt: new Date(2_000)
  }), 1_000), null);
  assert.equal(await resolveOwnerContext(cookie, async () => ({
    ownerId: "owner-123", expiresAt: new Date("invalid")
  }), 1_000), null);
});

test("owner context fails closed when session storage errors", async () => {
  const token = createSessionToken();
  await assert.rejects(
    resolveOwnerContext(`veer_session=${token}`, async () => { throw new Error("database unavailable"); }),
    /database unavailable/
  );
});
