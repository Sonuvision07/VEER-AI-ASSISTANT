import { timingSafeEqual } from "node:crypto";
import { sendJson } from "../../lib/cloudTaskStore.js";
import { learnTopic } from "../../lib/knowledgeLearning.js";

function authorized(req) {
  const expected = process.env.CRON_SECRET;
  const supplied = /^Bearer ([\x21-\x7e]{1,4096})$/.exec(req.headers?.authorization || "")?.[1];
  if (!expected || expected.length < 24 || !supplied) return false;
  const a = Buffer.from(expected, "utf8"), b = Buffer.from(supplied, "utf8");
  return a.length === b.length && timingSafeEqual(a, b);
}

function configuredTopics() {
  let parsed;
  try { parsed = JSON.parse(process.env.VEER_DAILY_LEARNING_TOPICS || "[]"); } catch { return []; }
  if (!Array.isArray(parsed) || parsed.length > 1) return [];
  return parsed.filter(topic => typeof topic === "string" && topic.trim().length > 0 && topic.trim().length <= 240)
    .map(topic => topic.trim());
}

export const config = { maxDuration: 60 };

export default async function handler(req, res) {
  res.setHeader("Cache-Control", "no-store");
  if (req.method !== "GET") {
    res.setHeader("Allow", "GET");
    return sendJson(res, 405, { ok: false, error: "Method not allowed" });
  }
  if (!authorized(req)) return sendJson(res, 401, { ok: false, error: "Unauthorized scheduled task" });
  const topics = configuredTopics();
  if (!topics.length) return sendJson(res, 200, { ok: true, skipped: true, reason: "Daily learning is disabled or has no valid topics" });

  const owner = process.env.VEER_CLOUD_OWNER_ID || "primary";
  const outcomes = [];
  for (const topic of topics) {
    try {
      const result = await learnTopic(owner, topic, 30);
      outcomes.push({ topic, saved: result.saved, citations: result.citation_count, provider: result.provider });
    } catch (error) {
      outcomes.push({ topic, saved: false, error: error?.status === 429 ? "Search quota reached" : "Learning failed" });
    }
  }
  return sendJson(res, 200, {
    ok: true,
    processed: outcomes.length,
    saved: outcomes.filter(item => item.saved).length,
    outcomes,
  });
}
