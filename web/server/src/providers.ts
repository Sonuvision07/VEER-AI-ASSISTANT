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

export function decryptProviderCredential(encryptedHex: string, ivHex: string, authTagHex: string, encryptionSecret: string): string {
  if (!/^[a-fA-F0-9]{64}$/.test(encryptionSecret)) throw new Error("Invalid credential encryption key.");
  if (!/^(?:[a-fA-F0-9]{2})+$/.test(encryptedHex)) throw new Error("Invalid encrypted credential payload.");
  if (!/^[a-fA-F0-9]{24}$/.test(ivHex)) throw new Error("Invalid credential IV.");
  if (!/^[a-fA-F0-9]{32}$/.test(authTagHex)) throw new Error("Invalid credential authentication tag.");
  const decipher = createDecipheriv("aes-256-gcm", Buffer.from(encryptionSecret, "hex"), Buffer.from(ivHex, "hex"));
  decipher.setAuthTag(Buffer.from(authTagHex, "hex"));
  return Buffer.concat([decipher.update(Buffer.from(encryptedHex, "hex")), decipher.final()]).toString("utf8");
}

export async function configuredProvidersWithVault(ownerId?: string): Promise<ProviderConfig[]> {
  const available = configuredProviders();
  const databaseUrl = process.env.DATABASE_URL || process.env.POSTGRES_URL;
  const encryptionSecret = process.env.VEER_CREDENTIAL_ENCRYPTION_KEY || "";
  if (!ownerId || !databaseUrl || !/^[a-fA-F0-9]{64}$/.test(encryptionSecret)) return available;
  try {
    const sql = neon(databaseUrl);
    const rows = await sql`SELECT provider,encrypted_data,iv,auth_tag FROM veer_provider_credentials WHERE owner=${ownerId}`;
    const key = Buffer.from(encryptionSecret, "hex");
    const saved = new Map<ProviderId,string>();
    for (const row of rows) {
      if (!["gemini","groq","openrouter","openai","xai"].includes(row.provider)) continue;
      const plain = decryptProviderCredential(row.encrypted_data, row.iv, row.auth_tag, encryptionSecret);
      if (plain) saved.set(row.provider as ProviderId, plain);
    }
    return definitions.flatMap(definition => {
      const envProvider = available.find(item => item.id === definition.id);
      const savedKey = saved.get(definition.id);
      const keyValue = envProvider?.key || savedKey;
      return keyValue ? [{ id:definition.id, key:keyValue, baseUrl:definition.baseUrl, model:envProvider?.model || process.env[definition.modelEnv]?.trim() || definition.fallbackModel }] : [];
    });
  } catch {
    // Vault outages must not take down chat; environment-configured providers remain available.
    return available;
  }
}

export type ProviderVaultHealth = {
  status: "disabled" | "misconfigured" | "connected" | "error";
  savedProviderCount: number;
  message: string;
};

export async function providerVaultHealth(ownerId?: string): Promise<ProviderVaultHealth> {
  const databaseUrl = process.env.DATABASE_URL || process.env.POSTGRES_URL;
  const encryptionSecret = process.env.VEER_CREDENTIAL_ENCRYPTION_KEY || "";
  if (!ownerId) {
    return { status: "disabled", savedProviderCount: 0, message: "An authenticated owner session is required to inspect saved credentials." };
  }
  if (!databaseUrl && !encryptionSecret) {
    return { status: "disabled", savedProviderCount: 0, message: "Credential vault is not configured." };
  }
  if (!databaseUrl || !/^[a-fA-F0-9]{64}$/.test(encryptionSecret)) {
    return { status: "misconfigured", savedProviderCount: 0, message: "Vault configuration is incomplete or invalid." };
  }
  try {
    const sql = neon(databaseUrl);
    const rows = await sql`SELECT provider,encrypted_data,iv,auth_tag FROM veer_provider_credentials WHERE owner=${ownerId}`;
    let validCount = 0;
    for (const row of rows) {
      if (!["gemini","groq","openrouter","openai","xai"].includes(row.provider)) continue;
      decryptProviderCredential(row.encrypted_data, row.iv, row.auth_tag, encryptionSecret);
      validCount++;
    }
    return { status: "connected", savedProviderCount: validCount, message: "Credential vault is reachable and encrypted records passed integrity checks." };
  } catch {
    return { status: "error", savedProviderCount: 0, message: "Vault could not be read or an encrypted record failed validation." };
  }
}

export function selectedProvider(available: ProviderConfig[] = configuredProviders()): ProviderConfig | undefined {
  const requested = (process.env.VEER_DEFAULT_PROVIDER || "gemini").toLowerCase() as ProviderId;
  return available.find(p => p.id === requested) || available[0];
}

/** Requested/default provider first, then remaining configured providers in stable order. */
export function providerFallbackOrder(available: ProviderConfig[], preferred?: ProviderId): ProviderConfig[] {
  const first = preferred
    ? available.find(provider => provider.id === preferred)
    : selectedProvider(available);
  if (!first) return [];
  if (preferred) return [first];
  return [first, ...available.filter(provider => provider.id !== first.id)];
}

export async function streamGeminiProvider(
  provider: ProviderConfig,
  systemInstruction: string,
  contents: Array<{ role: "user" | "model"; parts: Array<Record<string, unknown>> }>,
  maxTokens: number,
  signal: AbortSignal,
  onText: (text: string) => void
): Promise<void> {
  const response = await fetch("https://generativelanguage.googleapis.com/v1beta/models/" +
    encodeURIComponent(provider.model) + ":streamGenerateContent?alt=sse&key=" + encodeURIComponent(provider.key), {
    method: "POST", headers: { "Content-Type": "application/json" }, signal,
    body: JSON.stringify({ system_instruction: { parts: [{ text: systemInstruction }] },
      contents, generationConfig: { temperature: .7, maxOutputTokens: maxTokens } })
  });
  if (!response.ok || !response.body) throw new Error("Provider request failed (" + response.status + ").");
  const reader = response.body.getReader(), decoder = new TextDecoder();
  let pending = "";
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      pending += decoder.decode(value, { stream: true });
      const events = pending.split("\n\n"); pending = events.pop() || "";
      for (const event of events) for (const line of event.split("\n")) if (line.startsWith("data:")) {
        try {
          const packet = JSON.parse(line.slice(5).trim()) as { candidates?: Array<{ content?: { parts?: Array<{ text?: string }> } }> };
          const text = packet.candidates?.[0]?.content?.parts?.map(part => part.text || "").join("") || "";
          if (text) onText(text);
        } catch { /* Ignore malformed provider events. */ }
      }
    }
  } finally { reader.releaseLock(); }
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
    throw new Error("Provider request failed (" + response.status + ").");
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
