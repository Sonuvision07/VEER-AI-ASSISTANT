import { getDatabase, sendJson } from "./cloudTaskStore.js";
import { getUserSession, parseCookies, verifySessionCsrf } from "./secureSessionStore.js";
import { createOAuthTransaction } from "./oauthTransactionStore.js";
import { completeOAuthConnection } from "./oauthCallbackService.js";
import { getOAuthRedirectUri } from "./oauthProviderAdapters.js";

const PROVIDER_CONFIG = Object.freeze({
  github: {
    authorizeUrl: "https://github.com/login/oauth/authorize",
    clientIdEnv: "GITHUB_CLIENT_ID",
    scope: "read:user user:email",
  },
  google: {
    authorizeUrl: "https://accounts.google.com/o/oauth2/v2/auth",
    clientIdEnv: "GOOGLE_CLIENT_ID",
    scope: "openid email profile",
  },
});

function requiredSecret(env, name) {
  const value = env[name];
  if (typeof value !== "string" || Buffer.byteLength(value, "utf8") < 32) {
    throw new Error(name + "_not_configured");
  }
  return value;
}

export function buildOAuthAuthorizationUrl(provider, { clientId, redirectUri, state, codeChallenge }) {
  const config = PROVIDER_CONFIG[provider];
  if (!config) throw new TypeError("Unsupported OAuth provider");
  if (typeof clientId !== "string" || !clientId.trim() ||
      typeof redirectUri !== "string" || !redirectUri.startsWith("https://") ||
      typeof state !== "string" || !state ||
      typeof codeChallenge !== "string" || !/^[A-Za-z0-9_-]{43}$/.test(codeChallenge)) {
    throw new TypeError("Invalid OAuth authorization parameters");
  }
  const url = new URL(config.authorizeUrl);
  url.search = new URLSearchParams({
    client_id: clientId,
    redirect_uri: redirectUri,
    response_type: "code",
    scope: config.scope,
    state,
    code_challenge: codeChallenge,
    code_challenge_method: "S256",
    ...(provider === "google" ? { access_type: "offline", prompt: "consent" } : {}),
  }).toString();
  return url.toString();
}

function getSessionToken(req) {
  return parseCookies(req.headers?.cookie || "")["__Host-veer_session"];
}

function redirect(res, location) {
  res.statusCode = 303;
  res.setHeader("Location", location);
  res.setHeader("Cache-Control", "no-store");
  return res.end();
}

function settingsUrl(env, result) {
  const base = new URL("/settings/connections", env.VEER_PUBLIC_URL);
  base.searchParams.set("oauth", result);
  return base.toString();
}

/** POST start: requires an existing authenticated session and exact-origin CSRF proof. */
export async function handleOAuthStart(req, res, provider, {
  env = process.env,
  sql,
  now = Date.now(),
} = {}) {
  const config = PROVIDER_CONFIG[provider];
  if (!config) return sendJson(res, 404, { ok: false, error: "Unsupported provider" });
  res.setHeader("Cache-Control", "no-store");
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return sendJson(res, 405, { ok: false, error: "Method not allowed" });
  }

  try {
    sql ||= getDatabase();
    const sessionToken = getSessionToken(req);
    const session = await getUserSession({ sql, sessionToken, now });
    if (!session) return sendJson(res, 401, { ok: false, error: "Sign in before connecting an account." });

    const csrfCookie = parseCookies(req.headers?.cookie || "")["__Host-veer_csrf"];
    const csrfHeader = req.headers?.["x-veer-csrf"];
    const expectedOrigin = env.VEER_PUBLIC_URL;
    const validCsrf = await verifySessionCsrf({
      sql, sessionToken, csrfCookie, csrfHeader,
      origin: req.headers?.origin, expectedOrigin,
    });
    if (!validCsrf) return sendJson(res, 403, { ok: false, error: "Request origin or CSRF token is invalid." });

    const clientId = env[config.clientIdEnv];
    if (typeof clientId !== "string" || !clientId.trim()) {
      return sendJson(res, 503, { ok: false, error: "OAuth provider is not configured on the server." });
    }
    const redirectUri = getOAuthRedirectUri(provider, env);
    const transaction = await createOAuthTransaction({
      sql,
      ownerId: session.ownerId,
      provider,
      redirectUri,
      stateSecret: requiredSecret(env, "VEER_OAUTH_STATE_SECRET"),
      encryptionSecret: requiredSecret(env, "VEER_OAUTH_TRANSACTION_ENCRYPTION_KEY"),
      now,
    });
    const authorizationUrl = buildOAuthAuthorizationUrl(provider, {
      clientId, redirectUri, state: transaction.state, codeChallenge: transaction.codeChallenge,
    });
    return sendJson(res, 200, { ok: true, authorizationUrl, expiresAt: transaction.expiresAt });
  } catch {
    return sendJson(res, 503, { ok: false, error: "OAuth start is not configured or temporarily unavailable." });
  }
}

/** GET callback: owner is resolved only from the existing HttpOnly session cookie. */
export async function handleOAuthCallback(req, res, provider, {
  env = process.env,
  sql,
  fetchImpl = globalThis.fetch,
  now = Date.now(),
} = {}) {
  if (!PROVIDER_CONFIG[provider]) return sendJson(res, 404, { ok: false, error: "Unsupported provider" });
  res.setHeader("Cache-Control", "no-store");
  if (req.method !== "GET") {
    res.setHeader("Allow", "GET");
    return sendJson(res, 405, { ok: false, error: "Method not allowed" });
  }

  try {
    sql ||= getDatabase();
    const sessionToken = getSessionToken(req);
    const session = await getUserSession({ sql, sessionToken, now });
    if (!session) return sendJson(res, 401, { ok: false, error: "Sign in again before completing this connection." });

    const query = req.query || {};
    if (query.error) return redirect(res, settingsUrl(env, "failed"));
    const result = await completeOAuthConnection({
      sql,
      authenticatedOwnerId: session.ownerId,
      provider,
      state: query.state,
      code: query.code,
      stateSecret: requiredSecret(env, "VEER_OAUTH_STATE_SECRET"),
      encryptionSecret: requiredSecret(env, "VEER_OAUTH_TRANSACTION_ENCRYPTION_KEY"),
      env,
      fetchImpl,
      now,
    });
    return redirect(res, settingsUrl(env, result.ok ? "success" : "failed"));
  } catch {
    return sendJson(res, 503, { ok: false, error: "OAuth callback could not be completed." });
  }
}
