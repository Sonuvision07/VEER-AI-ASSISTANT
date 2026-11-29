import test from "node:test";
import assert from "node:assert/strict";
import { isValidKnowledgeBackupChecksum, matchesKnowledgeBackupChecksum } from "./backupChecksum.js";

const digest = "a".repeat(64);

test("accepts only SHA-256 checksum metadata with a 64-character hexadecimal digest", () => {
  assert.equal(isValidKnowledgeBackupChecksum({algorithm:"SHA-256",value:digest}), true);
  assert.equal(isValidKnowledgeBackupChecksum({algorithm:"SHA-256",value:digest.toUpperCase()}), true);
  assert.equal(isValidKnowledgeBackupChecksum({algorithm:"sha256",value:digest}), false);
  assert.equal(isValidKnowledgeBackupChecksum({algorithm:"SHA-1",value:digest}), false);
  assert.equal(isValidKnowledgeBackupChecksum({algorithm:"SHA-256",value:"a".repeat(63)}), false);
  assert.equal(isValidKnowledgeBackupChecksum({algorithm:"SHA-256",value:"a".repeat(65)}), false);
  assert.equal(isValidKnowledgeBackupChecksum({algorithm:"SHA-256",value:"g".repeat(64)}), false);
});

test("rejects absent, primitive, and array checksum metadata", () => {
  for (const value of [undefined, null, "", 42, [], ["SHA-256",digest]]) {
    assert.equal(isValidKnowledgeBackupChecksum(value), false);
  }
});

test("compares valid checksum digests case-insensitively", () => {
  const actual = "abcdef0123456789".repeat(4);
  assert.equal(matchesKnowledgeBackupChecksum(actual, {algorithm:"SHA-256",value:actual}), true);
  assert.equal(matchesKnowledgeBackupChecksum(actual, {algorithm:"SHA-256",value:actual.toUpperCase()}), true);
  assert.equal(matchesKnowledgeBackupChecksum(actual, {algorithm:"SHA-256",value:"0".repeat(64)}), false);
  assert.equal(matchesKnowledgeBackupChecksum(actual, {algorithm:"SHA-1",value:actual}), false);
  assert.equal(matchesKnowledgeBackupChecksum("short", {algorithm:"SHA-256",value:"short"}), false);
  assert.equal(matchesKnowledgeBackupChecksum("g".repeat(64), {algorithm:"SHA-256",value:"g".repeat(64)}), false);
  assert.equal(matchesKnowledgeBackupChecksum(null, {algorithm:"SHA-256",value:actual}), false);
});
