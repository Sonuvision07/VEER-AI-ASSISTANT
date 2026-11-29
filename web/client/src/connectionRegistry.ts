/** Provider/tool connection metadata. Keep tool-account auth distinct from model access. */
export type ConnectionState = "disconnected" | "connecting" | "connected" | "expired" | "needs_reauth" | "error" | "unsupported";
export type ConnectionKind = "model-provider" | "tool-connector";
export type AuthMethod = "api-key" | "official-oauth" | "mcp" | "unsupported";

export type ConnectionDefinition = {
  id: string;
  name: string;
  kind: ConnectionKind;
  auth: AuthMethod;
  status: ConnectionState;
  description: string;
  setupUrl?: string;
  note?: string;
};

export const connectionDefinitions: readonly ConnectionDefinition[] = [
  {id:"gemini",name:"Google Gemini",kind:"model-provider",auth:"api-key",status:"disconnected",description:"Model access via Gemini API key.",setupUrl:"https://aistudio.google.com/app/apikey"},
  {id:"openai",name:"OpenAI / ChatGPT models",kind:"model-provider",auth:"api-key",status:"disconnected",description:"API access; a ChatGPT subscription does not provide API credits.",setupUrl:"https://platform.openai.com/api-keys"},
  {id:"xai",name:"xAI / Grok models",kind:"model-provider",auth:"api-key",status:"disconnected",description:"API access; consumer subscription login is not a model API connection.",setupUrl:"https://console.x.ai/"},
  {id:"groq",name:"Groq",kind:"model-provider",auth:"api-key",status:"disconnected",description:"Model API access.",setupUrl:"https://console.groq.com/keys"},
  {id:"openrouter",name:"OpenRouter",kind:"model-provider",auth:"api-key",status:"disconnected",description:"Multi-model API access.",setupUrl:"https://openrouter.ai/keys"},
  {id:"anthropic",name:"Anthropic / Claude models",kind:"model-provider",auth:"unsupported",status:"unsupported",description:"Do not proxy Claude consumer sessions. Enable only with a supported API or documented third-party auth."},
  {id:"github",name:"GitHub",kind:"tool-connector",auth:"official-oauth",status:"disconnected",description:"OAuth tool connection; not a model provider."},
  {id:"google-drive",name:"Google Drive",kind:"tool-connector",auth:"official-oauth",status:"disconnected",description:"OAuth data connector; not Gemini model authentication."},
  {id:"google-calendar",name:"Google Calendar",kind:"tool-connector",auth:"official-oauth",status:"disconnected",description:"OAuth actions connector; not Gemini model authentication."},
] as const;

export function listConnections(kind?:ConnectionKind):ConnectionDefinition[] {
  return connectionDefinitions.filter(item=>kind===undefined||item.kind===kind).map(item=>({...item}));
}
