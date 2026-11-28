import { getDatabase } from "./cloudTaskStore.js";
import { KnowledgeStoreError } from "./knowledgeStore.js";

export async function ensureKnowledgeSettingsSchema(sql) {
  await sql`CREATE TABLE IF NOT EXISTS veer_knowledge_settings (
    owner TEXT PRIMARY KEY,
    daily_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    daily_topic TEXT NOT NULL DEFAULT '',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
  )`;
}

export async function getKnowledgeSettings(owner, { sql = getDatabase() } = {}) {
  if (typeof owner !== "string" || !owner.trim() || owner.length > 200) throw new KnowledgeStoreError("Knowledge owner is invalid", 401);
  await ensureKnowledgeSettingsSchema(sql);
  const rows = await sql`SELECT daily_enabled, daily_topic, updated_at FROM veer_knowledge_settings WHERE owner=${owner} LIMIT 1`;
  const row = rows[0];
  return { daily_enabled: Boolean(row?.daily_enabled), daily_topic: row?.daily_topic || "", updated_at: row?.updated_at || null };
}

export function validateKnowledgeSettings(input) {
  if (typeof owner !== "string" || !owner.trim() || owner.length > 200) throw new KnowledgeStoreError("Knowledge owner is invalid", 401);
  if (!input || typeof input !== "object" || Array.isArray(input) ||
      Object.keys(input).some(key => !["daily_enabled", "daily_topic"].includes(key)) ||
      typeof input.daily_enabled !== "boolean" || typeof input.daily_topic !== "string" ||
      input.daily_topic.trim().length > 240 || (input.daily_enabled && !input.daily_topic.trim())) {
    throw new KnowledgeStoreError("Provide a daily learning switch and a topic of at most 240 characters");
  }
  return { daily_enabled: input.daily_enabled, daily_topic: input.daily_topic.trim() };
}

export async function updateKnowledgeSettings(owner, input, { sql = getDatabase() } = {}) {
  if (typeof owner !== "string" || !owner.trim() || owner.length > 200) throw new KnowledgeStoreError("Knowledge owner is invalid", 401);
  const validated = validateKnowledgeSettings(input);
  await ensureKnowledgeSettingsSchema(sql);
  const rows = await sql`INSERT INTO veer_knowledge_settings(owner,daily_enabled,daily_topic,updated_at)
    VALUES(${owner},${validated.daily_enabled},${validated.daily_topic},NOW())
    ON CONFLICT(owner) DO UPDATE SET daily_enabled=EXCLUDED.daily_enabled,daily_topic=EXCLUDED.daily_topic,updated_at=NOW()
    RETURNING daily_enabled,daily_topic,updated_at`;
  return { daily_enabled: Boolean(rows[0].daily_enabled), daily_topic: rows[0].daily_topic, updated_at: rows[0].updated_at };
}
