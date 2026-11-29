import test from "node:test";
import assert from "node:assert/strict";
import { collectKnowledgeBackupLinks } from "./backupRestore.js";

const duplicate = "a".repeat(32);
const canonical = "b".repeat(32);

test("collects valid duplicate relationships from backup records", () => {
  assert.deepEqual(
    collectKnowledgeBackupLinks([{ id: duplicate, duplicate_of: canonical }]),
    [{ duplicate_id: duplicate, canonical_id: canonical }]
  );
});

test("ignores malformed, missing, and case-insensitive self relationships", () => {
  const result = collectKnowledgeBackupLinks([
    null,
    [],
    { id: "bad", duplicate_of: canonical },
    { id: duplicate, duplicate_of: "bad" },
    { id: duplicate, duplicate_of: duplicate.toUpperCase() },
    { id: duplicate },
    { id: duplicate, duplicate_of: null }
  ]);
  assert.deepEqual(result, []);
});

test("does not mutate backup records and safely handles non-array input", () => {
  const items = [{ id: duplicate, duplicate_of: canonical }];
  const before = JSON.stringify(items);
  assert.deepEqual(collectKnowledgeBackupLinks(null), []);
  assert.deepEqual(collectKnowledgeBackupLinks({}), []);
  collectKnowledgeBackupLinks(items);
  assert.equal(JSON.stringify(items), before);
});
