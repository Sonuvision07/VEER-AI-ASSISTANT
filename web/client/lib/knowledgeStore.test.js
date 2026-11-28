import test from "node:test";
import assert from "node:assert/strict";
import { validateKnowledgeRecord } from "./knowledgeStore.js";

const source = { title: "Official guide", url: "https://example.com/guide", snippet: "Grounded facts", publishedAt: "2026-11-01" };

test("validates and normalizes a source-grounded knowledge record", () => {
  const record = validateKnowledgeRecord({ topic: "  VEER   AI  ", summary: "  A cited summary.  ", sources: [source] });
  assert.equal(record.topic, "VEER AI");
  assert.equal(record.summary, "A cited summary.");
  assert.equal(record.sources[0].url, "https://example.com/guide");
  assert.equal(record.confidence, 0.5);
  assert.equal(record.reviewDays, 30);
  assert.match(record.contentHash, /^[a-f0-9]{64}$/);
});

test("dedupe hash is stable for equivalent topic and source order", () => {
  const a = validateKnowledgeRecord({ topic: "VEER", summary: "Persistent brain", sources: [source] });
  const b = validateKnowledgeRecord({ topic: " veer ", summary: " persistent brain ", sources: [source] });
  assert.equal(a.contentHash, b.contentHash);
});

test("rejects uncited, unsafe, oversized and invalid records", () => {
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "summary", sources: [] }), /1 to 5 cited/);
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "summary", sources: [{ ...source, url: "javascript:alert(1)" }] }), /not permitted/);
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "summary", sources: [{ ...source, url: "https://user:pass@example.com" }] }), /not permitted/);
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "summary", sources: [{ ...source, url: "http://localhost/admin" }] }), /not permitted/);
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "summary", sources: [{ ...source, url: "http://127.0.0.1/private" }] }), /not permitted/);
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "summary", sources: [{ ...source, title: "  " }] }), /title must contain/);
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "summary", sources: [source], confidence: 1.2 }), /between 0 and 1/);
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "summary", sources: [source], review_days: 0 }), /1 to 365/);
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "x".repeat(8_001), sources: [source] }), /1 to 8000/);
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "summary", sources: [source], extra: true }), /unsupported fields/);
});
