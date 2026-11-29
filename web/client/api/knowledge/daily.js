import { timingSafeEqual } from "node:crypto";
import { sendJson } from "../../lib/cloudTaskStore.js";
import { learnTopic } from "../../lib/knowledgeLearning.js";
import { getKnowledgeSettings } from "../../lib/knowledgeSettings.js";
import { runKnowledgeLearningCycle, evaluateSavedKnowledgeEvidence } from "../../lib/knowledgeLearningScheduler.js";
import { getSearchProviderConfig } from "../../lib/searchProvider.js";

export function isAuthorizedCronRequest(req, env = process.env) {
  const expected = env.CRON_SECRET;
  const supplied = /^Bearer ([\x21-\x7e]{1,4096})$/.exec(req.headers?.authorization || "")?.[1];
  if (!expected || expected.length < 24 || !supplied) return false;
  const a = Buffer.from(expected, "utf8"), b = Buffer.from(supplied, "utf8");
  return a.length === b.length && timingSafeEqual(a, b);
}

function hasResearchAiProvider(env = process.env) {
  return ["GEMINI_API_KEY", "GROQ_API_KEY", "OPENROUTER_API_KEY"]
    .some(key => typeof env[key] === "string" && env[key].trim().length > 0);
}

export const config = { maxDuration: 60 };

export default async function handler(req, res) {
  res.setHeader("Cache-Control", "no-store");
  if (req.method !== "GET") {
    res.setHeader("Allow", "GET");
    return sendJson(res, 405, { ok: false, error: "Method not allowed" });
  }
  if (!isAuthorizedCronRequest(req)) return sendJson(res, 401, { ok: false, error: "Unauthorized scheduled task" });

  const owner = process.env.VEER_CLOUD_OWNER_ID || "primary";
  try {
    let review;
    if (!getSearchProviderConfig().configured || !hasResearchAiProvider()) {
      review = { status: "skipped_missing_provider", selected: 0, reviewed: 0, failed: 0 };
    } else {
      review = await runKnowledgeLearningCycle({
        owner,
        limit: 10,
        reviewDays: 30,
        evaluateEvidence: evaluateSavedKnowledgeEvidence,
      });
    }

    const settings = await getKnowledgeSettings(owner);
    if (!settings.daily_enabled || !settings.daily_topic.trim()) {
      return sendJson(res, 200, {
        ok: true,
        review,
        daily_learning: { skipped: true, reason: "Daily learning is paused in VEER settings" },
      });
    }

    const topic = settings.daily_topic.trim();
    try {
      const result = await learnTopic(owner, topic, 30);
      return sendJson(res, 200, {
        ok: true,
        review,
        daily_learning: {
          skipped: false, processed: 1, saved: result.saved ? 1 : 0,
          topic, citations: result.citation_count, provider: result.provider,
        },
      });
    } catch (error) {
      return sendJson(res, 200, {
        ok: true,
        review,
        daily_learning: {
          skipped: false, processed: 1, saved: 0, topic,
          error: error?.status === 429 ? "Search quota reached" : "Learning failed",
        },
      });
    }
  } catch {
    return sendJson(res, 503, { ok: false, error: "Scheduled knowledge review is temporarily unavailable" });
  }
}
