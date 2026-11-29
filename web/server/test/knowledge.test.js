import test from "node:test";
import assert from "node:assert/strict";
import { normalizeKnowledgeContent, findKnowledgeReviewCandidates, knowledgeFingerprint, clampKnowledgeSearchLimit, escapeKnowledgeLikePattern, authorizeKnowledgeRequest, buildConversationKnowledgeCandidate, buildVerifiedKnowledgeContext, createKnowledgeCitationStreamFilter } from "../dist/knowledge.js";

test("knowledge normalization makes whitespace and Unicode-equivalent content deduplicate", () => {
  assert.equal(normalizeKnowledgeContent("  Hello   WORLD "), "hello world");
  assert.equal(knowledgeFingerprint("VEER  brain knowledge"), knowledgeFingerprint("veer brain   knowledge"));
});


test("knowledge search limits are finite and bounded", () => {
  assert.equal(clampKnowledgeSearchLimit(undefined), 8);
  assert.equal(clampKnowledgeSearchLimit(Number.NaN), 8);
  assert.equal(clampKnowledgeSearchLimit(0), 8);
  assert.equal(clampKnowledgeSearchLimit(-5), 1);
  assert.equal(clampKnowledgeSearchLimit(4.8), 4);
  assert.equal(clampKnowledgeSearchLimit(1000), 20);
});

test("knowledge phrase matching escapes SQL LIKE wildcard characters", () => {
  assert.equal(escapeKnowledgeLikePattern("100%_ready\\path"), "100\\%\\_ready\\\\path");
  assert.equal(escapeKnowledgeLikePattern("Ohm law"), "Ohm law");
});

test("knowledge API token is required and compared safely", () => {
  const old = process.env.VEER_KNOWLEDGE_API_TOKEN;
  process.env.VEER_KNOWLEDGE_API_TOKEN = "x".repeat(40);
  try {
    assert.equal(authorizeKnowledgeRequest(undefined), false);
    assert.equal(authorizeKnowledgeRequest("Bearer wrong"), false);
    assert.equal(authorizeKnowledgeRequest("Bearer " + "x".repeat(40)), true);
  } finally {
    if (old === undefined) delete process.env.VEER_KNOWLEDGE_API_TOKEN;
    else process.env.VEER_KNOWLEDGE_API_TOKEN = old;
  }
});

test("conversation learning is opt-in and always creates unverified candidates", () => {
  assert.equal(buildConversationKnowledgeCandidate(false, "Question here", "A sufficiently long answer for memory."), null);
  assert.equal(buildConversationKnowledgeCandidate(true, "  How does a relay work? ", "A relay uses an energized coil to operate contacts.").status, "unverified");
  const candidate = buildConversationKnowledgeCandidate(true, "How does a relay work?", "A relay uses an energized coil to operate contacts.", "conv-123");
  assert.equal(candidate.sourceType, "conversation");
  assert.equal(candidate.sourceRef, "conv-123");
  assert.match(candidate.content, /^Question: How does a relay work\?\nAnswer:/);
  assert.equal(buildConversationKnowledgeCandidate(true, "Hi", "Too short"), null);
});


test("verified knowledge context excludes unverified and rejected entries", () => {
  const context = buildVerifiedKnowledgeContext([
    { id: 12, title: "Ohm law", content: "Voltage equals current multiplied by resistance.", status: "verified", sourceRef: "Electrical basics" },
    { id: 13, title: "Unreviewed", content: "Do not include this unreviewed answer.", status: "unverified" },
    { id: 14, title: "Rejected", content: "Do not include this rejected answer.", status: "rejected" }
  ]);
  assert.match(context, /\[\[VEER_SOURCE:12\]\]/);
  assert.match(context, /Electrical basics/);
  assert.doesNotMatch(context, /Unreviewed|Rejected/);
});

test("verified knowledge context rejects invalid IDs and obeys bounds", () => {
  const context = buildVerifiedKnowledgeContext([
    { id: "not-a-number", title: "Bad ID", content: "This should never enter a citation context.", status: "verified" },
    { id: 22, title: "Good", content: "A".repeat(3000), status: "verified" }
  ], 700);
  assert.doesNotMatch(context, /Bad ID/);
  assert.match(context, /\[\[VEER_SOURCE:22\]\]/);
  assert.ok(context.length <= 700);
});

test("knowledge citation stream filter preserves allowed split tokens only", () => {
  const filter = createKnowledgeCitationStreamFilter(new Set(["[[VEER_SOURCE:22]]"]));
  assert.equal(filter.push("Fact [[VEER_SOU"), "Fact ");
  assert.equal(filter.push("RCE:22]] and [[VEER_SOURCE:99"), " [[VEER_SOURCE:22]] and ");
  assert.equal(filter.push("]] done"), " done");
  assert.equal(filter.flush(), "");
});

test("same-title divergent verified knowledge is flagged for human review only", () => {
  const candidates = findKnowledgeReviewCandidates(
    { title: "Transformer safety", content: "Always isolate the supply before maintenance." },
    [
      { id: 31, title: "Transformer safety", content: "Never work on energized equipment without isolation.", status: "verified" },
      { id: 32, title: "Transformer safety", content: "Always isolate the supply before maintenance.", status: "verified" },
      { id: 33, title: "Transformer safety", content: "Unreviewed conflicting note.", status: "unverified" },
      { id: 34, title: "Different title", content: "Different information.", status: "verified" }
    ]
  );
  assert.deepEqual(candidates, [{ id: "31", title: "Transformer safety" }]);
});

test("knowledge review candidate detection safely ignores invalid records", () => {
  assert.deepEqual(findKnowledgeReviewCandidates(
    { title: "Relay", content: "A new sufficiently long description." },
    [{ id: "bad", title: "Relay", content: "An older sufficiently long description.", status: "verified" }]
  ), []);
});

test("review candidate helper accepts numeric IDs and ignores invalid records", () => {
  assert.deepEqual(findKnowledgeReviewCandidates(
    { title: "Relay", content: "A new sufficiently long description." },
    [
      { id: 41, title: "Relay", content: "An older sufficiently long description.", status: "verified" },
      { id: "not-an-id", title: "Relay", content: "Another sufficiently long description.", status: "verified" }
    ]
  ), [{ id: "41", title: "Relay" }]);
});
