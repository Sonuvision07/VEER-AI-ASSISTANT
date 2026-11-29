import { consumeOAuthTransaction } from "./oauthTransactionStore.js";
import { createOAuthProviderAdapter, getOAuthRedirectUri } from "./oauthProviderAdapters.js";
import { saveOAuthConnection } from "./oauthTokenVault.js";

const PROVIDERS = new Set(["github", "google"]);

/**
 * Complete an OAuth account-link operation for an already authenticated owner.
 * authenticatedOwnerId MUST come from getUserSession(), never callback query/body data.
 * The function consumes state before exchanging the code and persists credentials encrypted.
 */
export async function completeOAuthConnection({
  sql,
  authenticatedOwnerId,
  provider,
  state,
  code,
  stateSecret,
  encryptionSecret,
  env = process.env,
  fetchImpl = globalThis.fetch,
  now = Date.now(),
}) {
  if (!PROVIDERS.has(provider)) return { ok: false, error: "unsupported_provider" };
  if (typeof code !== "string" || !code || code.length > 2048 ||
      typeof state !== "string" || !state || state.length > 2048) {
    return { ok: false, error: "invalid_callback_parameters" };
  }

  let redirectUri;
  try { redirectUri = getOAuthRedirectUri(provider, env); }
  catch { return { ok: false, error: "oauth_redirect_not_configured" }; }

  const transaction = await consumeOAuthTransaction({
    sql,
    state,
    ownerId: authenticatedOwnerId,
    provider,
    redirectUri,
    stateSecret,
    encryptionSecret,
    now,
  });
  if (!transaction.ok) return transaction;

  try {
    const adapter = createOAuthProviderAdapter(provider, { env, fetchImpl });
    const tokens = await adapter.exchangeCode({ code, redirectUri, codeVerifier: transaction.codeVerifier });
    const identity = await adapter.fetchVerifiedIdentity({ accessToken: tokens.accessToken });
    if (identity.provider !== provider || typeof identity.subject !== "string" ||
        identity.ownerId !== provider + ":" + identity.subject) {
      return { ok: false, error: "oauth_provider_identity_invalid" };
    }
    const connection = await saveOAuthConnection({
      sql,
      ownerId: authenticatedOwnerId,
      provider,
      subject: identity.subject,
      tokens,
      scopes: tokens.scope || "",
      encryptionSecret,
    });
    return {
      ok: true,
      connection: {
        provider: connection.provider,
        subject: connection.subject,
        username: identity.username ?? null,
        email: identity.email ?? null,
        emailVerified: identity.emailVerified ?? null,
        scopes: connection.scopes,
      },
    };
  } catch (error) {
    const message = typeof error?.message === "string" ? error.message : "";
    return {
      ok: false,
      error: message.startsWith("oauth_") ? message : "oauth_connection_failed",
    };
  }
}
