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
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "summary", sources: [source], confidence: 1.2 }), /between 0 and 1/);
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "summary", sources: [source], review_days: 0 }), /1 to 365/);
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "x".repeat(8_001), sources: [source] }), /1 to 8000/);
  assert.throws(() => validateKnowledgeRecord({ topic: "topic", summary: "summary", sources: [source], extra: true }), /unsupported fields/);
});

test("retrieval ranks human-verified knowledge before items needing review", async () => {
  let statement = "";
  let values = [];
  const sql = async (strings, ...params) => {
    statement = strings.join("?");
    values = params;
    return [{ knowledge_id: "saved-1", topic: "AI learning", relevance: 0.8 }];
  };
  const { retrieveKnowledge } = await import("./knowledgeStore.js");
  const rows = await retrieveKnowledge("owner-1", "AI   learning", { sql, limit: 3 });
  assert.equal(rows.length, 1);
  assert.match(statement, /websearch_to_tsquery/);
  assert.match(statement, /ts_rank_cd/);
  assert.match(statement, /review_status/);
  assert.match(statement, /ORDER BY CASE WHEN review_status = 'verified' THEN 0 ELSE 1 END ASC,\s*stale ASC, relevance DESC/);
  assert.deepEqual(values, ["AI OR learning", "owner-1", "AI OR learning", 3]);
});

test("retrieval rejects empty, oversized queries and invalid limits", async () => {
  const sql = async () => { throw new Error("database should not be called"); };
  const { retrieveKnowledge } = await import("./knowledgeStore.js");
  await assert.rejects(retrieveKnowledge("owner-1", " ", { sql }), /1 to 500/);
  await assert.rejects(retrieveKnowledge("owner-1", "x".repeat(501), { sql }), /1 to 500/);
  await assert.rejects(retrieveKnowledge("owner-1", "valid", { sql, limit: 6 }), /1 to 5/);
});

test("schema migration marks legacy records for review and allows null verification time", async () => {
  const statements = [];
  const sql = async (strings) => {
    const statement = strings.join(" ");
    statements.push(statement);
    return /INSERT INTO veer_schema_migrations/.test(statement) ? [{ migration_id: "knowledge_review_status_v1" }] : [];
  };
  const { ensureKnowledgeSchema } = await import("./knowledgeStore.js");
  await ensureKnowledgeSchema(sql);
  assert.ok(statements.some(s => /ADD COLUMN IF NOT EXISTS review_status TEXT NOT NULL DEFAULT 'needs_review'/.test(s)));
  assert.ok(statements.some(s => /ALTER COLUMN last_verified_at DROP NOT NULL/.test(s)));
  assert.ok(statements.some(s => /SET last_verified_at = NULL WHERE review_status = 'needs_review'/.test(s)));
});

test("newly saved AI knowledge is marked needs_review and never stamped verified", async () => {
  const statements = [];
  const sql = async (strings, ...params) => {
    const statement = strings.join("?");
    statements.push({ statement, params });
    if (/INSERT INTO veer_knowledge/.test(statement)) {
      return [{ knowledge_id: "saved-1", review_status: "needs_review", last_verified_at: null }];
    }
    return [];
  };
  const { saveKnowledge } = await import("./knowledgeStore.js");
  const result = await saveKnowledge("owner-1", { topic: "AI", summary: "Cited summary", sources: [source] }, {
    sql, now: () => new Date("2026-11-29T00:00:00.000Z"),
  });
  const insert = statements.find(call => /INSERT INTO veer_knowledge/.test(call.statement));
  assert.ok(insert);
  assert.match(insert.statement, /last_verified_at, review_after, review_status/);
  assert.match(insert.statement, /NULL, \?, 'needs_review'/);
  assert.match(insert.statement, /last_verified_at = NULL/);
  assert.equal(result.review_status, "needs_review");
  assert.equal(result.last_verified_at, null);
});

test("list and delete operations always scope SQL by authenticated owner", async () => {
  const calls = [];
  const sql = async (strings, ...params) => {
    const statement = strings.join("?");
    if (/SELECT|DELETE/i.test(statement)) calls.push({ statement, params });
    return [{ knowledge_id: "123e4567-e89b-12d3-a456-426614174000" }];
  };
  const { listKnowledge, deleteKnowledge } = await import("./knowledgeStore.js");
  await listKnowledge("owner-alpha", { sql, limit: 7 });
  await deleteKnowledge("owner-beta", "123e4567-e89b-12d3-a456-426614174000", { sql });
  assert.match(calls[0].statement, /FROM veer_knowledge WHERE owner=\?/);
  assert.equal(calls[0].params[0], "owner-alpha");
  assert.equal(calls[0].params[1], 7);
  assert.match(calls[1].statement, /WHERE owner = \? AND knowledge_id = \?/);
  assert.deepEqual(calls[1].params, ["owner-beta", "123e4567-e89b-12d3-a456-426614174000"]);
});

test("manual review updates are owner-scoped and only mark verified on explicit approval", async () => {
  const calls = [];
  const sql = async (strings, ...params) => {
    const statement = strings.join("?");
    if (/UPDATE veer_knowledge/.test(statement)) {
      calls.push({ statement, params });
      return [{ knowledge_id: params[0], review_status: statement.includes("'verified'") ? "verified" : "needs_review" }];
    }
    return [];
  };
  const { updateKnowledgeReview } = await import("./knowledgeStore.js");
  const id = "123e4567-e89b-12d3-a456-426614174000";
  const approved = await updateKnowledgeReview("owner-alpha", id, "verified", { sql });
  assert.equal(approved.review_status, "verified");
  assert.match(calls[0].statement, /review_status = 'verified', last_verified_at = NOW\(\)/);
  assert.match(calls[0].statement, /review_after = NOW\(\) \+ INTERVAL '30 days'/);
  assert.match(calls[0].statement, /RETURNING knowledge_id, topic, review_status, last_verified_at, review_after/);
  assert.match(calls[0].statement, /WHERE owner = \? AND knowledge_id = \?/);
  assert.deepEqual(calls[0].params, ["owner-alpha", id]);
  const reverted = await updateKnowledgeReview("owner-beta", id, "needs_review", { sql });
  assert.equal(reverted.review_status, "needs_review");
  assert.match(calls[1].statement, /last_verified_at = NULL/);
  assert.match(calls[1].statement, /RETURNING knowledge_id, topic, review_status, last_verified_at, review_after/);
  assert.deepEqual(calls[1].params, ["owner-beta", id]);
  await assert.rejects(updateKnowledgeReview("owner-alpha", id, "approved", { sql }), /verified or needs_review/);
});

test("manual review rejects malformed UUIDs before database access", async () => {
  const sql = async () => { throw new Error("database should not be called"); };
  const { updateKnowledgeReview } = await import("./knowledgeStore.js");
  await assert.rejects(
    updateKnowledgeReview("owner-alpha", "------------------------------------", "verified", { sql }),
    /Knowledge ID is invalid/,
  );
});

test("retrieval returns no records for a different owner and binds the owner filter", async () => {
  const calls = [];
  const sql = async (strings, ...params) => {
    const statement = strings.join("?");
    if (/SELECT knowledge_id/.test(statement)) calls.push({ statement, params });
    return [];
  };
  const { retrieveKnowledge } = await import("./knowledgeStore.js");
  const rows = await retrieveKnowledge("owner-b", "private topic", { sql, limit: 5 });
  assert.deepEqual(rows, []);
  assert.equal(calls.length, 1);
  assert.match(calls[0].statement, /WHERE owner = \?/);
  assert.equal(calls[0].params[1], "owner-b");
});

test("list, delete and review preserve not-found behavior for records owned by someone else", async () => {
  const calls = [];
  const sql = async (strings, ...params) => {
    const statement = strings.join("?");
    if (/SELECT knowledge_id|DELETE FROM veer_knowledge|UPDATE veer_knowledge/.test(statement)) {
      calls.push({ statement, params });
    }
    return [];
  };
  const { listKnowledge, deleteKnowledge, updateKnowledgeReview } = await import("./knowledgeStore.js");
  const id = "123e4567-e89b-12d3-a456-426614174000";
  assert.deepEqual(await listKnowledge("owner-b", { sql }), []);
  assert.equal(await deleteKnowledge("owner-b", id, { sql }), false);
  assert.equal(await updateKnowledgeReview("owner-b", id, "verified", { sql }), null);
  assert.equal(calls.length, 3);
  assert.match(calls[0].statement, /WHERE owner=\?/);
  assert.equal(calls[0].params[0], "owner-b");
  assert.match(calls[1].statement, /WHERE owner = \? AND knowledge_id = \?/);
  assert.deepEqual(calls[1].params, ["owner-b", id]);
  assert.match(calls[2].statement, /WHERE owner = \? AND knowledge_id = \?/);
  assert.deepEqual(calls[2].params, ["owner-b", id]);
});
