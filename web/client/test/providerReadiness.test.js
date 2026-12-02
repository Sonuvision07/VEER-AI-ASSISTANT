import test from "node:test";
import assert from "node:assert/strict";
import { getProviderReadiness } from "../lib/providerReadiness.js";

test("provider readiness reports no configured providers without exposing secrets", () => {
  const result = getProviderReadiness({});
  assert.equal(result.aiConfigured, false);
  assert.equal(result.aiProviderCount, 0);
  assert.equal(result.selectedAiProvider, null);
  assert.deepEqual(result.aiFallbackOrder, []);
  assert.ok(result.aiProviders.every((provider) => provider.configured === false));
  assert.ok(!JSON.stringify(result).includes("API_KEY"));
});

test("provider readiness selects configured preferred provider and deterministic fallback order", () => {
  const result = getProviderReadiness({
    GEMINI_API_KEY: "gemini-secret",
    GROQ_API_KEY: "groq-secret",
    OPENROUTER_API_KEY: "openrouter-secret",
    VEER_DEFAULT_PROVIDER: "groq",
  });
  assert.equal(result.aiConfigured, true);
  assert.equal(result.aiProviderCount, 3);
  assert.equal(result.selectedAiProvider, "groq");
  assert.deepEqual(result.aiFallbackOrder, ["groq", "gemini", "openrouter"]);
  assert.ok(!JSON.stringify(result).includes("secret"));
});

test("provider readiness falls back when preferred provider is not configured", () => {
  const result = getProviderReadiness({
    GROQ_API_KEY: "groq-secret",
    OPENAI_API_KEY: "openai-secret",
    VEER_DEFAULT_PROVIDER: "gemini",
  });
  assert.equal(result.selectedAiProvider, "groq");
  assert.deepEqual(result.aiFallbackOrder, ["groq", "openai"]);
});

test("provider readiness ignores blank keys and bounds public model labels", () => {
  const result = getProviderReadiness({
    GEMINI_API_KEY: "   ",
    XAI_API_KEY: "xai-secret",
    XAI_MODEL: "x".repeat(200),
  });
  assert.equal(result.aiProviderCount, 1);
  assert.equal(result.aiProviders[0].configured, false);
  assert.equal(result.aiProviders[4].model.length, 120);
});
