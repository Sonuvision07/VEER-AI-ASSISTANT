import { createDecipheriv } from "node:crypto";
import { neon } from "@neondatabase/serverless";

export type ProviderId = "gemini" | "groq" | "openrouter" | "openai" | "xai";
export type ProviderConfig = { id: ProviderId; key: string; baseUrl?: string; model: string };

const definitions: Array<{id:ProviderId;env:string;baseUrl?:string;modelEnv:string;fallbackModel:string}> = [
  { id:"gemini", env:"GEMINI_API_KEY", modelEnv:"GEMINI_MODEL", fallbackModel:"gemini-2.5-flash" },
  { id:"groq", env:"GROQ_API_KEY", baseUrl:"https://api.groq.com/openai/v1", modelEnv:"GROQ_MODEL", fallbackModel:"llama-3.3-70b-versatile" },
  { id:"openrouter", env:"OPENROUTER_API_KEY", baseUrl:"https://openrouter.ai/api/v1", modelEnv:"OPENROUTER_MODEL", fallbackModel:"openrouter/auto" },
  { id:"openai", env:"OPENAI_API_KEY", baseUrl:"https://api.openai.com/v1", modelEnv:"OPENAI_MODEL", fallbackModel:"gpt-4o-mini" },
  { id:"xai", env:"XAI_API_KEY", baseUrl:"https://api.x.ai/v1", modelEnv:"XAI_MODEL", fallbackModel:"grok-3-mini" },
];

export function configuredProviders(): ProviderConfig[] {
  return definitions.flatMap(d => {
    const key = process.env[d.env]?.trim();
    return key ? [{ id:d.id, key, baseUrl:d.baseUrl, model:process.env[d.modelEnv]?.trim() || d.fallbackModel }] : [];
  });
}

export function selectedProvider(available: ProviderConfig[] = configuredProviders()): ProviderConfig | undefined {
  const requested = (process.env.VEER_DEFAULT_PROVIDER || "gemini").toLowerCase() as ProviderId;
  return available.find(p => p.id === requested) || available[0];
}

export function decryptProviderCredential(encryptedHex: string, ivHex: string, authTagHex: string, encryptionSecret: string): string {
  if (!/^[a-fA-F0-9]{64}$/.test(encryptionSecret)) throw new Error("Invalid credential encryption key.");
  if (!/^(?:[a-fA-F0-9]{2})+$/.test(encryptedHex)) throw new Error("Invalid encrypted credential payload.");
  if (!/^[a-fA-F0-9]{24}$/.test(ivHex)) throw new Error("Invalid credential IV.");
  if (!/^[a-fA-F0-9]{32}$/.test(authTagHex)) throw new Error("Invalid credential authentication tag.");
  const decipher = createDecipheriv("aes-256-gcm", Buffer.from(encryptionSecret, "hex"), Buffer.from(ivHex, "hex"));
  decipher.setAuthTag(Buffer.from(authTagHex, "hex"));
  return Buffer.concat([decipher.update(Buffer.from(encryptedHex, "hex")), decipher.final()]).toString("utf8");
}

export async function configuredProvidersWithVault(): Promise<ProviderConfig[]> {
  const environmentProviders = configuredProviders();
  const databaseUrl = process.env.DATABASE_URL || process.env.POSTGRES_URL;
  const encryptionSecret = process.env.VEER_CREDENTIAL_ENCRYPTION_KEY || "";
  if (!databaseUrl || !/^[a-fA-F0-9]{64}$/.test(encryptionSecret)) return environmentProviders;
  try {
    const sql = neon(databaseUrl);
    const owner = process.env.VEER_CLOUD_OWNER_ID || "primary";
    const rows = await sql`SELECT provider,encrypted_data,iv,auth_tag FROM veer_provider_credentials WHERE owner=${owner}`;
    const saved = new Map<ProviderId,string>();
    for (const row of rows) {
      if (!["gemini","groq","openrouter","openai","xai"].includes(row.provider)) continue;
      const plain = decryptProviderCredential(String(row.encrypted_data), String(row.iv), String(row.auth_tag), encryptionSecret);
      if (plain) saved.set(row.provider as ProviderId, plain);
    }
    return definitions.flatMap(definition => {
      const envProvider = environmentProviders.find(item => item.id === definition.id);
      const savedKey = saved.get(definition.id);
      const keyValue = envProvider?.key || savedKey;
      return keyValue ? [{ id:definition.id, key:keyValue, baseUrl:definition.baseUrl, model:envProvider?.model || process.env[definition.modelEnv]?.trim() || definition.fallbackModel }] : [];
    });
  } catch {
    // A vault outage must not expose secrets or take down chat; environment providers remain available.
    return environmentProviders;
  }
}

export async function streamCompatibleProvider(
  provider: ProviderConfig,
  systemInstruction: string,
  messages: Array<{role:"user"|"assistant";content:string}>,
  maxTokens: number,
  signal: AbortSignal,
  onText: (text:string)=>void
): Promise<void> {
  if (!provider.baseUrl) throw new Error("This provider uses the Gemini adapter.");
  const response = await fetch(provider.baseUrl + "/chat/completions", {
    method:"POST",
    headers:{
      "Authorization":"Bearer " + provider.key,
      "Content-Type":"application/json",
      ...(provider.id === "openrouter" ? {"HTTP-Referer":process.env.PUBLIC_APP_URL || "https://veer-ai.app","X-Title":"VEER AI"} : {})
    },
    signal,
    body:JSON.stringify({
      model:provider.model,
      stream:true,
      max_tokens:maxTokens,
      messages:[{role:"system",content:systemInstruction},...messages.map(m=>({role:m.role,content:m.content}))]
    })
  });
  if (!response.ok || !response.body) {
    const detail = (await response.text().catch(()=> "")).slice(0,500);
    throw new Error("Provider request failed ("+response.status+"): "+detail);
  }
  const reader=response.body.getReader(), decoder=new TextDecoder();
  let pending="";
  try {
    while(true) {
      const {value,done}=await reader.read();
      if(done) break;
      pending+=decoder.decode(value,{stream:true});
      const events=pending.split("\n\n"); pending=events.pop() || "";
      for(const event of events) for(const line of event.split("\n")) {
        if(!line.startsWith("data:")) continue;
        const raw=line.slice(5).trim();
        if(!raw || raw==="[DONE]") continue;
        try {
          const packet=JSON.parse(raw) as {choices?:Array<{delta?:{content?:string|string[]}}>;error?:{message?:string}};
          if(packet.error?.message) throw new Error(packet.error.message);
          const value=packet.choices?.[0]?.delta?.content;
          const text=Array.isArray(value)?value.map(v=>typeof v==="string"?v:"").join(""):value;
          if(text) onText(text);
        } catch(e) {
          if(e instanceof Error && e.message !== "Unexpected end of JSON input") {
            if(e.message && !e.message.includes("JSON")) throw e;
          }
        }
      }
    }
  } finally { reader.releaseLock(); }
}

export function isRetryableProviderError(error: unknown): boolean {
  if (!(error instanceof Error) || error.name === "AbortError") return false;
  const match = error.message.match(/Provider request failed \((\d{3})\)/i);
  if (match) {
    const status = Number(match[1]);
    return status === 408 || status === 429 || status >= 500;
  }
  // Fetch network failures are commonly TypeError; do not retry arbitrary application errors.
  return error instanceof TypeError;
}

export function providerFallbackOrder(
  available: ProviderConfig[],
  preferredId?: ProviderId,
  allowFallback = true
): ProviderConfig[] {
  const first = preferredId
    ? available.find(item => item.id === preferredId)
    : selectedProvider(available);
  if (!first) return [];
  if (!allowFallback) return [first];
  // Gemini has a different wire protocol; fallback candidates here must use the compatible adapter.
  return [first, ...available.filter(item => item.id !== first.id && item.id !== "gemini" && Boolean(item.baseUrl))];
}

export async function streamGeminiProvider(
  provider: ProviderConfig,
  systemInstruction: string,
  contents: Array<{role:"user"|"model";parts:Array<Record<string,unknown>>}>,
  maxTokens: number,
  signal: AbortSignal,
  onText: (text:string)=>void
): Promise<void> {
  if (provider.id !== "gemini") throw new Error("Gemini adapter received a different provider.");
  const response = await fetch("https://generativelanguage.googleapis.com/v1beta/models/" +
    encodeURIComponent(provider.model) + ":streamGenerateContent?alt=sse&key=" + encodeURIComponent(provider.key), {
    method:"POST", headers:{"Content-Type":"application/json"}, signal,
    body:JSON.stringify({system_instruction:{parts:[{text:systemInstruction}]},contents,generationConfig:{temperature:.7,maxOutputTokens:maxTokens}})
  });
  if (!response.ok || !response.body) {
    const status=response.status;
    await response.body?.cancel().catch(()=>undefined);
    throw new Error("Provider request failed ("+status+"): Gemini upstream rejected the request.");
  }
  const reader=response.body.getReader(), decoder=new TextDecoder();
  let pending="";
  try {
    while(true) {
      const {value,done}=await reader.read();
      if(done) break;
      pending+=decoder.decode(value,{stream:true});
      const events=pending.split("\n\n"); pending=events.pop() || "";
      for(const event of events) for(const line of event.split("\n")) if(line.startsWith("data:")) {
        const raw=line.slice(5).trim();
        if(!raw || raw==="[DONE]") continue;
        const packet=JSON.parse(raw) as {candidates?:Array<{content?:{parts?:Array<{text?:string}>}}>;error?:{message?:string;code?:number}};
        if(packet.error) throw new Error("Provider request failed ("+(packet.error.code || 502)+"): "+(packet.error.message || "Gemini stream error"));
        const text=packet.candidates?.[0]?.content?.parts?.map(part=>part.text || "").join("") || "";
        if(text) onText(text);
      }
    }
  } finally { reader.releaseLock(); }
}


/** Run one upstream attempt with its own deadline while preserving client cancellation. */
export async function runWithProviderTimeout<T>(
  timeoutMs: number,
  parentSignal: AbortSignal,
  run: (signal: AbortSignal) => Promise<T>
): Promise<T> {
  if (!Number.isFinite(timeoutMs) || timeoutMs < 1) throw new TypeError("Provider timeout must be positive.");
  const attempt = new AbortController();
  let timedOut = false;
  const abortFromParent = () => attempt.abort(parentSignal.reason);
  if (parentSignal.aborted) abortFromParent();
  else parentSignal.addEventListener("abort", abortFromParent, { once: true });
  const timer = setTimeout(() => {
    timedOut = true;
    attempt.abort(new Error("Provider attempt timed out."));
  }, timeoutMs);
  try {
    return await run(attempt.signal);
  } catch (error) {
    if (timedOut) throw new Error("Provider request failed (408): provider timeout");
    throw error;
  } finally {
    clearTimeout(timer);
    parentSignal.removeEventListener("abort", abortFromParent);
  }
}


type CircuitRecord = { failures: number; openedAt: number | null; lastFailureAt: number | null; lastSuccessAt: number | null; halfOpenInFlight: boolean };
const providerCircuits = new Map<ProviderId, CircuitRecord>();
const CIRCUIT_FAILURE_THRESHOLD = 3;
const CIRCUIT_COOLDOWN_MS = 30_000;

function circuitRecord(id: ProviderId): CircuitRecord {
  let record = providerCircuits.get(id);
  if (!record) {
    record = { failures: 0, openedAt: null, lastFailureAt: null, lastSuccessAt: null, halfOpenInFlight: false };
    providerCircuits.set(id, record);
  }
  return record;
}

/** Circuit state is process-local and deliberately excludes credentials. */
export function providerCircuitStatus(id: ProviderId, now = Date.now()) {
  const record = circuitRecord(id);
  const open = record.openedAt !== null && now - record.openedAt < CIRCUIT_COOLDOWN_MS;
  const remainingMs = open ? Math.max(0, CIRCUIT_COOLDOWN_MS - (now - record.openedAt!)) : 0;
  return {
    provider: id,
    state: open ? "open" as const : record.failures >= CIRCUIT_FAILURE_THRESHOLD ? "half_open" as const : "closed" as const,\n    halfOpenInFlight: record.halfOpenInFlight,
    consecutiveFailures: record.failures,
    remainingMs,
    lastFailureAt: record.lastFailureAt,
    lastSuccessAt: record.lastSuccessAt,
  };
}

export function providerCircuitAllowsAttempt(id: ProviderId, now = Date.now()): boolean {
  return providerCircuitStatus(id, now).state !== "open";
}

export function recordProviderSuccess(id: ProviderId, now = Date.now()): void {
  const record = circuitRecord(id);
  record.failures = 0;
  record.openedAt = null;
  record.lastSuccessAt = now;
}

export function recordProviderFailure(id: ProviderId, error: unknown, now = Date.now()): void {
  if (!isRetryableProviderError(error)) return;
  const record = circuitRecord(id);
  record.failures += 1;
  record.lastFailureAt = now;
  if (record.failures >= CIRCUIT_FAILURE_THRESHOLD) record.openedAt = now;
}

export function resetProviderCircuitsForTests(): void {
  providerCircuits.clear();
}


const CIRCUIT_OWNER = () => process.env.VEER_CLOUD_OWNER_ID || "primary";
function circuitDatabase() {
  const url = process.env.DATABASE_URL || process.env.POSTGRES_URL;
  return url ? neon(url) : null;
}

/**
 * Shared circuit reservation. The conditional UPSERT is a single atomic
 * PostgreSQL statement, so only one instance can claim the half-open probe.
 * If storage is not configured or the migration is absent, use process-local
 * state rather than taking inference offline.
 */
export async function acquirePersistentProviderAttempt(id: ProviderId, now = new Date()): Promise<boolean> {
  const sql = circuitDatabase();
  if (!sql) return providerCircuitAllowsAttempt(id, now.getTime());
  try {
    const rows = await sql`
      INSERT INTO veer_provider_health (owner_id, provider_id, failure_count, probe_in_flight, updated_at)
      VALUES (${CIRCUIT_OWNER()}, ${id}, 0, false, now())
      ON CONFLICT (owner_id, provider_id) DO UPDATE SET
        probe_in_flight = CASE
          WHEN veer_provider_health.failure_count >= ${CIRCUIT_FAILURE_THRESHOLD}
            AND veer_provider_health.opened_at <= now() - (${CIRCUIT_COOLDOWN_MS} * interval '1 millisecond')
          THEN true ELSE veer_provider_health.probe_in_flight END,
        updated_at = now()
      WHERE veer_provider_health.failure_count < ${CIRCUIT_FAILURE_THRESHOLD}
        OR veer_provider_health.opened_at IS NULL
        OR (veer_provider_health.opened_at <= now() - (${CIRCUIT_COOLDOWN_MS} * interval '1 millisecond')
            AND veer_provider_health.probe_in_flight = false)
      RETURNING provider_id
    `;
    return rows.length > 0;
  } catch {
    return providerCircuitAllowsAttempt(id, now.getTime());
  }
}

export async function recordPersistentProviderSuccess(id: ProviderId, now = new Date()): Promise<void> {
  recordProviderSuccess(id, now.getTime());
  const sql = circuitDatabase();
  if (!sql) return;
  try {
    await sql`
      INSERT INTO veer_provider_health (owner_id, provider_id, failure_count, probe_in_flight, last_success_at, updated_at)
      VALUES (${CIRCUIT_OWNER()}, ${id}, 0, false, ${now.toISOString()}::timestamptz, now())
      ON CONFLICT (owner_id, provider_id) DO UPDATE SET
        failure_count = 0, opened_at = NULL, probe_in_flight = false,
        last_success_at = ${now.toISOString()}::timestamptz, updated_at = now()
    `;
  } catch { /* Keep inference available if health persistence is temporarily unavailable. */ }
}

export async function recordPersistentProviderFailure(id: ProviderId, error: unknown, now = new Date()): Promise<void> {
  recordProviderFailure(id, error, now.getTime());
  const sql = circuitDatabase();
  if (!sql) return;
  try {
    if (!isRetryableProviderError(error)) {
      await sql`UPDATE veer_provider_health SET probe_in_flight = false, updated_at = now()
        WHERE owner_id = ${CIRCUIT_OWNER()} AND provider_id = ${id}`;
      return;
    }
    await sql`
      INSERT INTO veer_provider_health (owner_id, provider_id, failure_count, opened_at, probe_in_flight, last_failure_at, updated_at)
      VALUES (${CIRCUIT_OWNER()}, ${id}, 1, NULL, false, ${now.toISOString()}::timestamptz, now())
      ON CONFLICT (owner_id, provider_id) DO UPDATE SET
        failure_count = veer_provider_health.failure_count + 1,
        opened_at = CASE WHEN veer_provider_health.failure_count + 1 >= ${CIRCUIT_FAILURE_THRESHOLD}
          THEN ${now.toISOString()}::timestamptz ELSE veer_provider_health.opened_at END,
        probe_in_flight = false,
        last_failure_at = ${now.toISOString()}::timestamptz,
        updated_at = now()
    `;
  } catch { /* Process-local breaker remains active as a fallback. */ }
}

export async function persistentProviderHealth(id: ProviderId) {
  const sql = circuitDatabase();
  if (sql) {
    try {
      const rows = await sql`SELECT failure_count, opened_at, probe_in_flight, last_failure_at, last_success_at
        FROM veer_provider_health WHERE owner_id = ${CIRCUIT_OWNER()} AND provider_id = ${id} LIMIT 1`;
      if (rows.length) {
        const row = rows[0];
        const failures = Number(row.failure_count || 0);
        const openedAt = row.opened_at ? new Date(String(row.opened_at)).getTime() : null;
        const remainingMs = openedAt === null ? 0 : Math.max(0, CIRCUIT_COOLDOWN_MS - (Date.now() - openedAt));
        return {
          provider: id,
          state: remainingMs > 0 ? "open" as const : failures >= CIRCUIT_FAILURE_THRESHOLD ? "half_open" as const : "closed" as const,
          consecutiveFailures: failures,
          remainingMs,
          halfOpenInFlight: Boolean(row.probe_in_flight),
          lastFailureAt: row.last_failure_at ? new Date(String(row.last_failure_at)).getTime() : null,
          lastSuccessAt: row.last_success_at ? new Date(String(row.last_success_at)).getTime() : null
        };
      }
    } catch { /* Return process-local health if migration/database is unavailable. */ }
  }
  return providerCircuitStatus(id);
}
