export type ProviderId = "gemini" | "groq" | "openrouter" | "openai" | "xai";
type ProviderConfig = { id: ProviderId; key: string; baseUrl?: string; model: string };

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

export function selectedProvider(): ProviderConfig | undefined {
  const available = configuredProviders();
  const requested = (process.env.VEER_DEFAULT_PROVIDER || "gemini").toLowerCase() as ProviderId;
  return available.find(p => p.id === requested) || available[0];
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
