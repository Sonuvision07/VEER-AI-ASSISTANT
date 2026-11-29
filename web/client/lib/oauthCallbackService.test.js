import test from "node:test";
import assert from "node:assert/strict";
import { completeOAuthConnection } from "./oauthCallbackService.js";

test("callback rejects missing state/code and unsupported providers before exchange", async () => {
  const result = await completeOAuthConnection({ provider: "custom", code: "x", state: "x" });
  assert.deepEqual(result, { ok: false, error: "unsupported_provider" });
  const invalid = await completeOAuthConnection({ provider: "github", code: "", state: "" });
  assert.deepEqual(invalid, { ok: false, error: "invalid_callback_parameters" });
});
