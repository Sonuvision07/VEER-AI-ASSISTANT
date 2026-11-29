import test from "node:test";
import assert from "node:assert/strict";
import { createSessionToken } from "../dist/auth.js";
import { resolveOwnerContext, isOwnerMutationOriginAllowed } from "../dist/ownerContext.js";
import { isAllowedOrigin } from "../dist/auth.js";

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

test("owner Knowledge mutations require the exact configured Origin", () => {
  const owner = { ownerId: "owner-1", expiresAt: new Date(Date.now() + 60_000) };
  const expected = "https://veer.example";
  assert.equal(isOwnerMutationOriginAllowed(owner, expected, expected, isAllowedOrigin), true);
  assert.equal(isOwnerMutationOriginAllowed(owner, "https://attacker.example", expected, isAllowedOrigin), false);
  assert.equal(isOwnerMutationOriginAllowed(owner, undefined, expected, isAllowedOrigin), false);
});

test("administrator bearer route policy is not blocked by owner-cookie Origin policy", () => {
  // This helper only imposes Origin checks on owner-cookie mutations.
  // Administrator bearer authorization is independently checked by validKnowledgeToken.
  assert.equal(isOwnerMutationOriginAllowed(null, undefined, "https://veer.example", isAllowedOrigin), true);
});

test("owner identity resolver ignores any client-supplied owner identifier", async () => {
  const token = createSessionToken();
  const context = await resolveOwnerContext(
    `veer_session=${token}`,
    async () => ({ ownerId: "session-owner", expiresAt: new Date(Date.now() + 60_000) })
  );
  assert.equal(context?.ownerId, "session-owner");
  // The resolver accepts only cookie + server-side lookup; there is no body/query ownerId parameter.
});
