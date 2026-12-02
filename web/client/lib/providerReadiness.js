const PROVIDERS = [
  { id: "gemini", key: "GEMINI_API_KEY", model: "GEMINI_MODEL" },
  { id: "groq", key: "GROQ_API_KEY", model: "GROQ_MODEL" },
  { id: "openrouter", key: "OPENROUTER_API_KEY", model: "OPENROUTER_MODEL" },
  { id: "openai", key: "OPENAI_API_KEY", model: "OPENAI_MODEL" },
  { id: "xai", key: "XAI_API_KEY", model: "XAI_MODEL" },
];

/**
 * Reports provider readiness without ever returning credentials.
 * The preferred provider is used first only when it is configured;
 * otherwise the first configured provider becomes the safe fallback.
 */
export function getProviderReadiness(env = process.env) {
  const providers = PROVIDERS.map((provider) => ({
    id: provider.id,
    configured: typeof env[provider.key] === "string" && env[provider.key].trim().length > 0,
    model: typeof env[provider.model] === "string" && env[provider.model].trim()
      ? env[provider.model].trim().slice(0, 120)
      : null,
  }));
  const configured = providers.filter((provider) => provider.configured);
  const requested = typeof env.VEER_DEFAULT_PROVIDER === "string"
    ? env.VEER_DEFAULT_PROVIDER.trim().toLowerCase()
    : "";
  const selected = configured.find((provider) => provider.id === requested) || configured[0] || null;
  const fallbackOrder = selected
    ? [selected.id, ...configured.filter((provider) => provider.id !== selected.id).map((provider) => provider.id)]
    : [];
  return {
    aiConfigured: configured.length > 0,
    aiProviderCount: configured.length,
    selectedAiProvider: selected?.id || null,
    aiFallbackOrder: fallbackOrder,
    aiProviders: providers,
  };
}
