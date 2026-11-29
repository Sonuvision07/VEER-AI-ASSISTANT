import test from "node:test";
import assert from "node:assert/strict";
import { authenticateKnowledgeReview, parseKnowledgeId, parseKnowledgeLimit, parseKnowledgeStatus, resolveKnowledgeEditStatus } from "./knowledgeReview.js";

const token = "x".repeat(40);
test("review authentication requires a strong configured token and exact bearer match", () => {
  assert.equal(authenticateKnowledgeReview("Bearer " + token, token), true);
  assert.equal(authenticateKnowledgeReview("Bearer " + token, "y".repeat(40)), false);
  assert.equal(authenticateKnowledgeReview("Bearer short", token), false);
  assert.equal(authenticateKnowledgeReview("Bearer " + token, ""), false);
});
test("knowledge IDs accept only positive decimal integers", () => {
  assert.equal(parseKnowledgeId("123"), "123");
  for (const value of ["0", "-1", "1.2", "1;DROP", "99999999999999999999"]) assert.equal(parseKnowledgeId(value), null);
});
test("review status and page size are allow-listed", () => {
  assert.equal(parseKnowledgeStatus("verified"), "verified");
  assert.equal(parseKnowledgeStatus("rejected"), "rejected");
  assert.equal(parseKnowledgeStatus("other"), null);
  assert.equal(parseKnowledgeLimit("100"), 100);
  assert.equal(parseKnowledgeLimit("101"), null);
});

test("knowledge content edits always require a fresh human review", () => {
  for (const priorStatus of ["verified", "unverified", "rejected"]) {
    assert.deepEqual(resolveKnowledgeEditStatus({ isEdit: true, hasStatus: false, requestedStatus: null }), { ok: true, status: "unverified" }, priorStatus);
  }
});
test("knowledge edits cannot smuggle a verified status transition", () => {
  assert.deepEqual(resolveKnowledgeEditStatus({ isEdit: true, hasStatus: true, requestedStatus: "verified" }), {
    ok: false,
    error: "Edit content and change review status in separate requests."
  });
});
test("status-only review transitions remain allow-listed", () => {
  assert.deepEqual(resolveKnowledgeEditStatus({ isEdit: false, hasStatus: true, requestedStatus: "verified" }), { ok: true, status: "verified" });
  assert.equal(resolveKnowledgeEditStatus({ isEdit: false, hasStatus: true, requestedStatus: "unknown" }).ok, false);
  assert.equal(resolveKnowledgeEditStatus({ isEdit: false, hasStatus: false, requestedStatus: null }).ok, false);
});
