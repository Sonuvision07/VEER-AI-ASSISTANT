import { authenticate, CloudTaskError, getDatabase, sendJson, setCors } from "../../lib/cloudTaskStore.js";

const PROVIDER_KEYS = [
  ["gemini", "GEMINI_API_KEY"],
  ["groq", "GROQ_API_KEY"],
  ["openrouter", "OPENROUTER_API_KEY"],
];

export async function getKnowledgeHealth({ env = process.env, databaseFactory = getDatabase } = {}) {
  const providers = PROVIDER_KEYS
    .filter(([, key]) => typeof env[key] === "string" && env[key].trim())
    .map(([name]) => name);
  const cloudAuthConfigured = typeof env.VEER_CLOUD_API_TOKEN === "string" &&
    env.VEER_CLOUD_API_TOKEN.length >= 32;
  let database = "missing";
  if (env.DATABASE_URL || env.POSTGRES_URL) {
    try {
      const sql = databaseFactory();
      await sql`SELECT 1 AS veer_health_check`;
      database = "ready";
    } catch {
      database = "unavailable";
    }
  }
  return {
    ok: database === "ready" && providers.length > 0 && cloudAuthConfigured,
    checks: {
      database,
      cloudAuth: cloudAuthConfigured ? "configured" : "missing",
      aiProviders: providers,
      hasAiProvider: providers.length > 0,
    },
  };
}

export default async function handler(req, res) {
  setCors(req, res);
  res.setHeader("Access-Control-Allow-Methods", "GET, OPTIONS");
  res.setHeader("Cache-Control", "no-store");
  if (req.method === "OPTIONS") { res.statusCode = 204; return res.end(); }
  if (req.method !== "GET") {
    res.setHeader("Allow", "GET, OPTIONS");
    return sendJson(res, 405, { ok: false, error: "Method not allowed" });
  }
  try {
    authenticate(req);
    const health = await getKnowledgeHealth();
    return sendJson(res, health.ok ? 200 : 503, health);
  } catch (error) {
    const status = error instanceof CloudTaskError ? error.status : 500;
    return sendJson(res, status, {
      ok: false,
      error: status === 401 ? error.message : "Knowledge health check is temporarily unavailable",
    });
  }
}
