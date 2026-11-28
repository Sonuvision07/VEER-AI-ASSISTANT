import test from "node:test";
import assert from "node:assert/strict";
import { getBootstrapBatch, KNOWLEDGE_PACKS } from "./knowledgeBootstrapCatalog.js";

test("catalog exposes multiple curated packs with a substantial seed curriculum", () => {
  assert.deepEqual(Object.keys(KNOWLEDGE_PACKS), ["foundation", "india", "technology", "career", "life_skills", "business", "agriculture", "culture", "advanced_science", "creative_media"]);
  assert.ok(Object.values(KNOWLEDGE_PACKS).reduce((sum, topics) => sum + topics.length, 0) >= 110);
});

test("bootstrap batches are bounded, ordered and resumable", () => {
  const first = getBootstrapBatch("foundation", 0, 1);
  const second = getBootstrapBatch("foundation", first.next_index, 1);
  assert.equal(first.topics.length, 1);
  assert.equal(first.next_index, 1);
  assert.equal(second.start_index, 1);
  assert.equal(second.topics[0], KNOWLEDGE_PACKS.foundation[1]);
  assert.equal(first.done, false);
});

test("final batch reports completion and no topics beyond the catalog", () => {
  const total = KNOWLEDGE_PACKS.india.length;
  const last = getBootstrapBatch("india", total - 1, 1);
  assert.equal(last.topics.length, 1);
  assert.equal(last.done, true);
  assert.equal(last.next_index, total);
});

test("rejects unknown packs, invalid cursors and oversized batches", () => {
  assert.throws(() => getBootstrapBatch("unknown"), /Unknown knowledge pack/);
  assert.throws(() => getBootstrapBatch("foundation", -1), /non-negative/);
  assert.throws(() => getBootstrapBatch("foundation", 0, 2), /batch_size must be 1/);
  assert.throws(() => getBootstrapBatch("foundation", 999), /outside/);
});
