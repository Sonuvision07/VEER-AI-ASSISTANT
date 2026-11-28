import test from "node:test";
import assert from "node:assert/strict";
import { validateKnowledgeSettings } from "./knowledgeSettings.js";

test("normalizes a valid daily learning topic", () => {
  assert.deepEqual(validateKnowledgeSettings({ daily_enabled: true, daily_topic: "  AI safety  " }), {
    daily_enabled: true,
    daily_topic: "AI safety",
  });
});

test("allows daily learning to be paused with an empty topic", () => {
  assert.deepEqual(validateKnowledgeSettings({ daily_enabled: false, daily_topic: "" }), {
    daily_enabled: false,
    daily_topic: "",
  });
});

test("rejects invalid switches, topics, and unexpected fields", () => {
  assert.throws(() => validateKnowledgeSettings({ daily_enabled: "true", daily_topic: "AI" }), /daily learning switch/);
  assert.throws(() => validateKnowledgeSettings({ daily_enabled: true, daily_topic: " " }), /daily learning switch/);
  assert.throws(() => validateKnowledgeSettings({ daily_enabled: false, daily_topic: "x".repeat(241) }), /daily learning switch/);
  assert.throws(() => validateKnowledgeSettings({ daily_enabled: false, daily_topic: "", owner: "other" }), /daily learning switch/);
  assert.throws(() => validateKnowledgeSettings(null), /daily learning switch/);
});
