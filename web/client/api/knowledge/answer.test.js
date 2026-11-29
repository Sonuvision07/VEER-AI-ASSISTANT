import test from "node:test";
import assert from "node:assert/strict";
import { validateAnswerInput } from "./answer.js";

test("normalizes a valid question", () => {
  assert.deepEqual(validateAnswerInput({ query: "  How does VEER learn?  " }), {
    query: "How does VEER learn?",
  });
});

test("rejects empty, oversized and unsupported answer requests", () => {
  assert.throws(() => validateAnswerInput({ query: " " }), /1 to 500/);
  assert.throws(() => validateAnswerInput({ query: "x".repeat(501) }), /1 to 500/);
  assert.throws(() => validateAnswerInput({ query: "hello", owner: "attacker" }), /1 to 500/);
  assert.throws(() => validateAnswerInput([]), /1 to 500/);
});
