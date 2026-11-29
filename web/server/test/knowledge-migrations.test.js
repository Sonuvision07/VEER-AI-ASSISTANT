import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";

const migration001 = await readFile(new URL("../migrations/001_add_knowledge_owner_id.sql", import.meta.url), "utf8");
const migration002 = await readFile(new URL("../migrations/002_owner_scoped_knowledge_dedupe.sql", import.meta.url), "utf8");

function normalized(sql) {
  return sql.replace(/--[^\n]*/g, " ").replace(/\s+/g, " ").trim().toLowerCase();
}

test("migration 001 adds nullable owner scope without adopting legacy records", () => {
  const sql = normalized(migration001);
  assert.match(sql, /^begin;/);
  assert.match(sql, /alter table veer_knowledge_items add column if not exists owner_id text;/);
  assert.match(sql, /create index if not exists veer_knowledge_items_owner_created_idx on veer_knowledge_items \(owner_id, created_at desc\);/);
  assert.match(sql, /commit;$/);
  assert.doesNotMatch(sql, /owner_id\s+text\s+not null/);
  assert.doesNotMatch(sql, /update\s+veer_knowledge_items/);
  assert.doesNotMatch(sql, /drop\s+(constraint|index)/);
});

test("migration 002 replaces global content-hash uniqueness with disjoint legacy and owner namespaces", () => {
  const sql = normalized(migration002);
  assert.match(sql, /^begin;/);
  assert.match(sql, /add column if not exists owner_id text/);
  assert.match(sql, /where conrelid = 'veer_knowledge_items'::regclass and contype = 'u' and conkey = array\[content_hash_attnum\]/);
  assert.match(sql, /drop constraint %i/);
  assert.match(sql, /create unique index if not exists veer_knowledge_legacy_content_hash_uidx on veer_knowledge_items \(content_hash\) where owner_id is null/);
  assert.match(sql, /create unique index if not exists veer_knowledge_owner_content_hash_uidx on veer_knowledge_items \(owner_id, content_hash\) where owner_id is not null/);
  assert.match(sql, /raise exception 'veer_knowledge_items\.content_hash column is missing'/);
  assert.match(sql, /commit;$/);
  assert.doesNotMatch(sql, /update\s+veer_knowledge_items\s+set\s+owner_id/);
  assert.doesNotMatch(sql, /delete\s+from\s+veer_knowledge_items/);
});

test("migration 002 keeps legacy and owner uniqueness predicates aligned with application upserts", async () => {
  const knowledge = await readFile(new URL("../src/knowledge.ts", import.meta.url), "utf8");
  const source = normalized(knowledge);
  const migration = normalized(migration002);
  assert.match(source, /on conflict \(content_hash\) where owner_id is null/);
  assert.match(source, /on conflict \(owner_id, content_hash\) where owner_id is not null/);
  assert.match(migration, /where owner_id is null/);
  assert.match(migration, /where owner_id is not null/);
});

test("owner writes remain guarded by the explicit migration-readiness feature flag", async () => {
  const index = await readFile(new URL("../src/index.ts", import.meta.url), "utf8");
  assert.match(index, /VEER_OWNER_KNOWLEDGE_WRITES_ENABLED/);
  assert.match(index, /ownerKnowledgeWritesEnabled/);
});
