import test from "node:test";
import assert from "node:assert/strict";
import { ownerKnowledgeWritesAllowed } from "../dist/knowledgeAccess.js";

test("owner Knowledge writes require a valid session owner and migration readiness", () => {
  assert.equal(ownerKnowledgeWritesAllowed("owner-1", true), true);
  assert.equal(ownerKnowledgeWritesAllowed("owner-1", false), false);
  assert.equal(ownerKnowledgeWritesAllowed(undefined, true), false);
  assert.equal(ownerKnowledgeWritesAllowed("", true), false);
  assert.equal(ownerKnowledgeWritesAllowed("   ", true), false);
  assert.equal(ownerKnowledgeWritesAllowed("x".repeat(129), true), false);
});
