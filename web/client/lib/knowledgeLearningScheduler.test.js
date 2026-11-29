import test from "node:test";
import assert from "node:assert/strict";
import { runKnowledgeLearningCycle } from "./knowledgeLearningScheduler.js";

const owner = "owner-1";
const id1 = "123e4567-e89b-12d3-a456-426614174000";
const id2 = "123e4567-e89b-12d3-a456-426614174001";
const now = () => new Date("2026-11-29T04:00:00.000Z");

function makeSql({ due = [{ knowledge_id: id1 }, { knowledge_id: id2 }], lease = true } = {}) {
  const calls = [];
  const sql = async (strings, ...values) => {
    const statement = strings.join(" ").replace(/\s+/g, " ").trim();
    calls.push({ statement, values });
    if (/INSERT INTO veer_knowledge_review_leases/.test(statement)) return lease ? [{ lease_token: values[1] }] : [];
    if (/UPDATE veer_knowledge_review_leases/.test(statement)) return [{ lease_token: values[1] ?? "renewed" }];
    if (/SELECT lease_token\s+FROM veer_knowledge_review_leases/.test(statement)) return [{ lease_token: values[1] }];
    if (/SELECT knowledge_id, topic, review_after/.test(statement)) return due;
    return [];
  };
  return { sql, calls };
}

test("skips safely when no evidence evaluator is configured", async () => {
  const { sql, calls } = makeSql();
  const result = await runKnowledgeLearningCycle({ owner, sql, now });
  assert.equal(result.status, "skipped_missing_evaluator");
  assert.equal(calls.some(call => /SELECT knowledge_id, topic, review_after/.test(call.statement)), false);
});

test("selects only due records for the supplied owner and caps batch size", async () => {
  const { sql, calls } = makeSql({ due: [{ knowledge_id: id1 }] });
  const result = await runKnowledgeLearningCycle({
    owner, sql, now, limit: 1,
    evaluateEvidence: async () => ({ verdict: "supported" }),
    verify: async input => ({ verification_id: "v1", verdict: "supported", owner: input.owner }),
  });
  const dueQuery = calls.find(call => /SELECT knowledge_id, topic, review_after/.test(call.statement));
  assert.deepEqual(dueQuery.values.slice(0, 2), [owner, now().toISOString()]);
  assert.equal(dueQuery.values[2], 1);
  assert.equal(result.reviewed, 1);
  assert.equal(result.results[0].status, "reviewed");
});

test("isolates per-record failures and continues the batch", async () => {
  const { sql } = makeSql();
  let attempts = 0;
  const result = await runKnowledgeLearningCycle({
    owner, sql, now,
    evaluateEvidence: async () => ({ verdict: "supported" }),
    verify: async () => {
      attempts += 1;
      if (attempts === 1) throw new Error("temporary provider failure");
      return { verification_id: "v2", verdict: "mixed" };
    },
  });
  assert.equal(attempts, 2);
  assert.equal(result.failed, 1);
  assert.equal(result.reviewed, 1);
  assert.equal(result.status, "completed_with_errors");
});

test("does not run a second cycle while an owner lease is active", async () => {
  const { sql, calls } = makeSql({ lease: false });
  const result = await runKnowledgeLearningCycle({
    owner, sql, now, evaluateEvidence: async () => ({ verdict: "supported" }),
    verify: async () => { throw new Error("must not run"); },
  });
  assert.equal(result.status, "already_running");
  assert.equal(calls.some(call => /SELECT knowledge_id, topic, review_after/.test(call.statement)), false);
});

test("rejects invalid owner and unbounded batch sizes", async () => {
  const { sql } = makeSql();
  await assert.rejects(runKnowledgeLearningCycle({ owner: "", sql }), /owner is invalid/);
  await assert.rejects(runKnowledgeLearningCycle({
    owner, sql, limit: 500, evaluateEvidence: async () => ({}),
  }), /batch limit must be from 1 to 50/);
});

test("requires an audit result before moving the next review date", async () => {
  const { sql, calls } = makeSql({ due: [{ knowledge_id: id1 }] });
  const result = await runKnowledgeLearningCycle({
    owner, sql, now, evaluateEvidence: async () => ({}),
    verify: async () => ({ verdict: "supported" }),
  });
  assert.equal(result.failed, 1);
  assert.equal(calls.some(call => /UPDATE veer_knowledge\s+SET/.test(call.statement)), false);
});

import { evaluateSavedKnowledgeEvidence } from "./knowledgeLearningScheduler.js";

test("parses a constrained AI verdict only when synthesis cites supplied evidence", async () => {
  const result = await evaluateSavedKnowledgeEvidence({
    claim: { topic: "Battery safety", summary: "The device has thermal protection." },
    evidence: [{ title: "Manual", url: "https://example.org/manual", snippet: "Thermal protection is described." }],
  }, {
    synthesize: async input => {
      assert.match(input.query, /Battery safety/);
      return {
        answer: '{"verdict":"supported","confidence":0.88,"rationale":"Manual confirms the feature."} [S1]',
        citations: [{ id: "S1", url: "https://example.org/manual" }],
      };
    },
  });
  assert.deepEqual(result, {
    verdict: "supported",
    confidence: 0.88,
    rationale: "Manual confirms the feature.",
  });
});

test("rejects citations that do not match the supplied evidence URLs", async () => {
  await assert.rejects(evaluateSavedKnowledgeEvidence({
    claim: { topic: "Topic", summary: "Claim" },
    evidence: [{ title: "Source", url: "https://example.org/real", snippet: "Evidence" }],
  }, {
    synthesize: async () => ({
      answer: '{"verdict":"supported","confidence":0.9,"rationale":"Looks true."} [S1]',
      citations: [{ id: "S1", url: "https://attacker.example/fake" }],
    }),
  }), /citations do not match supplied sources/);
});

test("fails closed when AI verdict has no cited evidence", async () => {
  await assert.rejects(evaluateSavedKnowledgeEvidence({
    claim: { topic: "Topic", summary: "Claim" },
    evidence: [{ title: "Source", url: "https://example.org", snippet: "Evidence" }],
  }, {
    synthesize: async () => ({
      answer: '{"verdict":"supported","confidence":0.9,"rationale":"Looks true."}',
      citations: [],
    }),
  }), /no source citations/);
});

test("rejects malformed or out-of-range AI verdict JSON", async () => {
  await assert.rejects(evaluateSavedKnowledgeEvidence({
    claim: { topic: "Topic", summary: "Claim" },
    evidence: [{ title: "Source", url: "https://example.org", snippet: "Evidence" }],
  }, {
    synthesize: async () => ({
      answer: '{"verdict":"maybe","confidence":4,"rationale":""} [S1]',
      citations: [{ id: "S1", url: "https://example.org" }],
    }),
  }), /invalid verdict/);
});


test("releases the owner lease when due-record selection fails", async () => {
  const calls = [];
  const sql = async (strings, ...values) => {
    const statement = strings.join(" ").replace(/\s+/g, " ").trim();
    calls.push({ statement, values });
    if (/INSERT INTO veer_knowledge_review_leases/.test(statement)) {
      return [{ lease_token: values[1] }];
    }
    if (/SELECT knowledge_id, topic, review_after/.test(statement)) {
      throw new Error("temporary database failure");
    }
    return [];
  };
  await assert.rejects(runKnowledgeLearningCycle({
    owner,
    sql,
    now,
    evaluateEvidence: async () => ({ verdict: "supported" }),
  }), /temporary database failure/);
  const release = calls.find(call => /DELETE FROM veer_knowledge_review_leases/.test(call.statement));
  assert.ok(release, "lease cleanup query should run after selection failure");
  assert.equal(release.values[0], owner);
  assert.ok(release.values[1], "lease cleanup must be scoped to the acquired token");
});


test("renews the owner lease before each record in a batch", async () => {
  const { sql, calls } = makeSql({ due: [{ knowledge_id: id1 }, { knowledge_id: id2 }] });
  const result = await runKnowledgeLearningCycle({
    owner, sql, now, evaluateEvidence: async () => ({ verdict: "supported" }),
    verify: async () => ({ verification_id: "saved-audit", verdict: "supported" }),
  });
  const renewals = calls.filter(call => /UPDATE veer_knowledge_review_leases/.test(call.statement));
  assert.equal(renewals.length, 2);
  assert.ok(renewals.every(call => /lease_token =/.test(call.statement)));
  assert.equal(result.reviewed, 2);
});

test("stops the batch when its owner lease can no longer be renewed", async () => {
  let verified = 0;
  const calls = [];
  const sql = async (strings, ...values) => {
    const statement = strings.join(" ").replace(/\s+/g, " ").trim();
    calls.push({ statement, values });
    if (/INSERT INTO veer_knowledge_review_leases/.test(statement)) return [{ lease_token: values[1] }];
    if (/UPDATE veer_knowledge_review_leases/.test(statement)) return [];
    if (/SELECT knowledge_id, topic, review_after/.test(statement)) {
      return [{ knowledge_id: id1 }, { knowledge_id: id2 }];
    }
    return [];
  };
  const result = await runKnowledgeLearningCycle({
    owner, sql, now, evaluateEvidence: async () => ({ verdict: "supported" }),
    verify: async () => { verified += 1; return { verification_id: "audit", verdict: "supported" }; },
  });
  assert.equal(verified, 0);
  assert.equal(result.failed, 1);
  assert.equal(result.selected, 2);
  assert.equal(result.results.length, 1, "later records must not be attempted after lease loss");
  assert.equal(result.results[0].status, "failed");
  assert.equal(calls.filter(call => /UPDATE veer_knowledge_review_leases/.test(call.statement)).length, 1);
  assert.ok(calls.some(call => /DELETE FROM veer_knowledge_review_leases/.test(call.statement)));
});


test("preserves the primary scheduler error when lease cleanup also fails", async () => {
  const calls = [];
  const primary = new Error("due-record query failed");
  const cleanup = new Error("lease cleanup failed");
  const sql = async (strings, ...values) => {
    const statement = strings.join(" ").replace(/\s+/g, " ").trim();
    calls.push(statement);
    if (/INSERT INTO veer_knowledge_review_leases/.test(statement)) return [{ lease_token: values[1] }];
    if (/SELECT knowledge_id, topic, review_after/.test(statement)) throw primary;
    if (/DELETE FROM veer_knowledge_review_leases/.test(statement)) throw cleanup;
    return [];
  };
  await assert.rejects(runKnowledgeLearningCycle({
    owner, sql, now, evaluateEvidence: async () => ({ verdict: "supported" }),
  }), error => error === primary);
  assert.ok(calls.some(statement => /DELETE FROM veer_knowledge_review_leases/.test(statement)));
});

test("surfaces lease cleanup errors after an otherwise successful cycle", async () => {
  const sql = async (strings, ...values) => {
    const statement = strings.join(" ").replace(/\s+/g, " ").trim();
    if (/INSERT INTO veer_knowledge_review_leases/.test(statement)) return [{ lease_token: values[1] }];
    if (/UPDATE veer_knowledge_review_leases/.test(statement)) return [{ lease_token: values[1] }];
    if (/SELECT knowledge_id, topic, review_after/.test(statement)) return [];
    if (/DELETE FROM veer_knowledge_review_leases/.test(statement)) throw new Error("cleanup unavailable");
    return [];
  };
  await assert.rejects(runKnowledgeLearningCycle({
    owner, sql, now, evaluateEvidence: async () => ({ verdict: "supported" }),
  }), /cleanup unavailable/);
});


test("old cycle cleanup cannot delete a replacement owner lease", async () => {
  let activeToken = null;
  const calls = [];
  const sql = async (strings, ...values) => {
    const statement = strings.join(" ").replace(/\s+/g, " ").trim();
    calls.push({ statement, values });
    if (/INSERT INTO veer_knowledge_review_leases/.test(statement)) {
      activeToken = values[1];
      return [{ lease_token: activeToken }];
    }
    if (/SELECT knowledge_id, topic, review_after/.test(statement)) {
      return [{ knowledge_id: id1 }];
    }
    if (/UPDATE veer_knowledge_review_leases/.test(statement)) {
      return [{ lease_token: activeToken }];
    }
    if (/SELECT lease_token\s+FROM veer_knowledge_review_leases/.test(statement)) {
      return [{ lease_token: activeToken }];
    }
    if (/UPDATE veer_knowledge\s+SET/.test(statement)) {
      // A replacement cycle takes over after the old cycle confirms ownership,
      // but before its finally block attempts token-scoped cleanup.
      activeToken = "replacement-cycle-token";
      return [];
    }
    if (/DELETE FROM veer_knowledge_review_leases/.test(statement)) {
      if (values[1] === activeToken) activeToken = null;
      return [];
    }
    return [];
  };
  const result = await runKnowledgeLearningCycle({
    owner, sql, now, evaluateEvidence: async () => ({ verdict: "supported" }),
    verify: async () => ({ verification_id: "saved-audit", verdict: "supported" }),
  });
  const release = calls.find(call => /DELETE FROM veer_knowledge_review_leases/.test(call.statement));
  assert.ok(release);
  assert.notEqual(release.values[1], activeToken);
  assert.equal(activeToken, "replacement-cycle-token", "replacement lease must remain active");
  assert.equal(result.reviewed, 1);
});

test("does not advance a review date after verification loses its lease", async () => {
  const calls = [];
  let replaced = false;
  const sql = async (strings, ...values) => {
    const statement = strings.join(" ").replace(/\s+/g, " ").trim();
    calls.push({ statement, values });
    if (/INSERT INTO veer_knowledge_review_leases/.test(statement)) return [{ lease_token: values[1] }];
    if (/UPDATE veer_knowledge_review_leases/.test(statement)) return [{ lease_token: values[1] }];
    if (/SELECT knowledge_id, topic, review_after/.test(statement)) return [{ knowledge_id: id1 }];
    if (/SELECT lease_token\s+FROM veer_knowledge_review_leases/.test(statement)) {
      return replaced ? [] : [{ lease_token: values[1] }];
    }
    return [];
  };
  const result = await runKnowledgeLearningCycle({
    owner, sql, now, evaluateEvidence: async () => ({ verdict: "supported" }),
    verify: async () => {
      replaced = true;
      return { verification_id: "saved-audit", verdict: "supported" };
    },
  });
  assert.equal(result.failed, 1);
  assert.equal(result.reviewed, 0);
  assert.equal(calls.some(call => /UPDATE veer_knowledge\s+SET/.test(call.statement)), false);
  assert.ok(calls.some(call => /SELECT lease_token\s+FROM veer_knowledge_review_leases/.test(call.statement)));
});
