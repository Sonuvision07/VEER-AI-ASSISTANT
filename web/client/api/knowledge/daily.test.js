import test from "node:test";
import assert from "node:assert/strict";
import { isAuthorizedCronRequest } from "./daily.js";

const secret = "a-long-test-secret-value-with-more-than-24-chars";

test("accepts only an exact Bearer token matching the configured cron secret", () => {
  assert.equal(isAuthorizedCronRequest({ headers: { authorization: "Bearer " + secret } }, { CRON_SECRET: secret }), true);
  assert.equal(isAuthorizedCronRequest({ headers: { authorization: "bearer " + secret } }, { CRON_SECRET: secret }), false);
  assert.equal(isAuthorizedCronRequest({ headers: { authorization: secret } }, { CRON_SECRET: secret }), false);
  assert.equal(isAuthorizedCronRequest({ headers: { authorization: "Bearer " + secret + "x" } }, { CRON_SECRET: secret }), false);
});

test("rejects missing, weak, and absent authorization secrets", () => {
  assert.equal(isAuthorizedCronRequest({ headers: {} }, { CRON_SECRET: secret }), false);
  assert.equal(isAuthorizedCronRequest({ headers: { authorization: "Bearer " + secret } }, {}), false);
  assert.equal(isAuthorizedCronRequest({ headers: { authorization: "Bearer short" } }, { CRON_SECRET: "short" }), false);
  assert.equal(isAuthorizedCronRequest({}, { CRON_SECRET: secret }), false);
});

function createResponse() {
  return {
    headers: {},
    setHeader(name, value) { this.headers[name] = value; },
    end(body) { this.body = body; return this; },
  };
}

test("scheduled endpoint rejects unsupported methods before doing any work", async () => {
  const { default: handler } = await import("./daily.js");
  const res = createResponse();
  await handler({ method: "POST", headers: {} }, res);
  assert.equal(res.statusCode, 405);
  assert.equal(res.headers.Allow, "GET");
  assert.equal(res.headers["Cache-Control"], "no-store");
  assert.deepEqual(JSON.parse(res.body), { ok: false, error: "Method not allowed" });
});

test("scheduled endpoint rejects unauthenticated GET requests before accessing providers or storage", async () => {
  const { default: handler } = await import("./daily.js");
  const res = createResponse();
  await handler({ method: "GET", headers: { authorization: "Bearer invalid-token" } }, res);
  assert.equal(res.statusCode, 401);
  assert.equal(res.headers["Cache-Control"], "no-store");
  assert.deepEqual(JSON.parse(res.body), { ok: false, error: "Unauthorized scheduled task" });
});
