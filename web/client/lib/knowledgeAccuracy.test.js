import test from "node:test";
import assert from "node:assert/strict";
import { assessKnowledgeRecord, detectKnowledgeConflicts } from "./knowledgeAccuracy.js";
import { answerWithKnowledge } from "./knowledgeAnswer.js";

const now = new Date("2026-11-29T00:00:00.000Z");

test("assesses source quality and flags overdue or low-confidence knowledge", () => {
  const assessment = assessKnowledgeRecord({
    confidence: 0.4,
    review_after: "2026-11-01T00:00:00.000Z",
    sources: [{ title: "Gov guide", url: "https://example.gov.in/guide", publishedAt: "2026-10-01T00:00:00.000Z" }],
  }, { now });
  assert.equal(assessment.source_quality, "high");
  assert.equal(assessment.stale, true);
  assert.equal(assessment.needs_verification, true);
  assert.ok(assessment.warnings.includes("review_overdue"));
  assert.ok(assessment.warnings.includes("low_confidence"));
});

test("does not treat domain reputation as proof and flags missing sources", () => {
  const assessment = assessKnowledgeRecord({ confidence: 0.5, sources: [] }, { now });
  assert.equal(assessment.source_quality, "low");
  assert.equal(assessment.needs_verification, true);
  assert.deepEqual(assessment.warnings, ["no_cited_sources", "weak_source_signals"]);
});

test("detects exact-topic disagreement without selecting a winning claim", () => {
  const conflicts = detectKnowledgeConflicts([
    { topic: "Battery life", summary: "The battery lasts 8 hours." },
    { topic: " battery   LIFE ", summary: "The battery lasts 12 hours." },
    { topic: "Charging", summary: "USB-C charging." },
  ]);
  assert.deepEqual(conflicts, [{
    topic: "battery life",
    conflicting_versions: 2,
    requires_review: true,
  }]);
});

test("answer response exposes quality and conflict metadata for saved notes", async () => {
  const result = await answerWithKnowledge("owner-1", "battery life", {
    retrieveKnowledge: async () => [
      { knowledge_id: "k1", topic: "Battery life", summary: "Eight hours.", confidence: 0.8,
        review_after: "2027-01-01T00:00:00.000Z",
        sources: [{ title: "Guide", url: "https://example.gov.in/guide", snippet: "Eight hours." }] },
      { knowledge_id: "k2", topic: " battery life ", summary: "Twelve hours.", confidence: 0.7,
        review_after: "2027-01-01T00:00:00.000Z",
        sources: [{ title: "Guide", url: "https://example.gov.in/guide-2", snippet: "Twelve hours." }] },
    ],
    liveSearch: false,
    now,
    synthesizeResearch: async ({ sources }) => ({
      answer: "The saved notes disagree.",
      citations: sources.map(source => source.url),
      provider: "test",
    }),
  });
  assert.equal(result.saved_knowledge_quality.length, 2);
  assert.equal(result.saved_knowledge_conflicts.length, 1);
  assert.equal(result.saved_knowledge_conflicts[0].requires_review, true);
});
