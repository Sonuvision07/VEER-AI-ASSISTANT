import test from "node:test";
import assert from "node:assert/strict";
import { buildVerifiedKnowledgeContext } from "./verifiedKnowledge.js";

test("verified knowledge context includes source metadata and content", () => {
  const context = buildVerifiedKnowledgeContext([{
    title: "Ohm's law", content: "Voltage equals current multiplied by resistance.",
    sourceType: "manual", sourceRef: "https://example.com/ohms-law", status: "verified"
  }]);
  assert.match(context, /Verified knowledge: Ohm's law/);
  assert.match(context, /https:\/\/example.com\/ohms-law/);
  assert.match(context, /Voltage equals current/);
});
test("unverified and rejected records are excluded defensively", () => {
  const context = buildVerifiedKnowledgeContext([
    { title: "draft", content: "Unverified content should not enter context.", status: "unverified" },
    { title: "bad", content: "Rejected content should not enter context.", status: "rejected" },
    { title: "trusted", content: "Only reviewed material is included.", status: "verified" }
  ]);
  assert.doesNotMatch(context, /Unverified content|Rejected content/);
  assert.match(context, /Only reviewed material/);
});
test("context is bounded and ignores empty entries", () => {
  const context = buildVerifiedKnowledgeContext([
    { title: "empty", content: " " },
    { title: "large", content: "x".repeat(4000), status: "verified" }
  ], 700);
  assert.ok(context.length <= 700);
  assert.match(context, /large/);
});
test("empty or invalid results produce no context", () => {
  assert.equal(buildVerifiedKnowledgeContext([]), "");
  assert.equal(buildVerifiedKnowledgeContext(null), "");
});
