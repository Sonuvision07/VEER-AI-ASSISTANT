const PROVIDERS = Object.freeze({
  github: {
    clientIdEnv: "GITHUB_CLIENT_ID",
    clientSecretEnv: "GITHUB_CLIENT_SECRET",
    tokenUrl: "https://github.com/login/oauth/access_token",
    identityUrl: "https://api.github.com/user",
    tokenFormat: "form",
    identityHeaders: { Accept: "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28" },
  },
  google: {
    clientIdEnv: "GOOGLE_CLIENT_ID",
    clientSecretEnv: "GOOGLE_CLIENT_SECRET",
    tokenUrl: "https://oauth2.googleapis.com/token",
    identityUrl: "https://openidconnect.googleapis.com/v1/userinfo",
    tokenFormat: "form",
    identityHeaders: {},
  },
});

const TIMEOUT_MS = 8_000;

function requiredString(value, name) {
  if (typeof value !== "string" || !value.trim()) throw new TypeError(name + " is required");
  return value.trim();
}

async function requestJson(fetchImpl, url, options) {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), TIMEOUT_MS);
  try {
    const response = await fetchImpl(url, { ...options, signal: controller.signal, redirect: "error" });
    let payload;
    try { payload = await response.json(); } catch { throw new Error("oauth_provider_invalid_json"); }
    if (!response.ok) throw new Error("oauth_provider_http_" + response.status);
    if (!payload || typeof payload !== "object" || Array.isArray(payload)) {
      throw new Error("oauth_provider_invalid_response");
    }
    return payload;
  } catch (error) {
    if (controller.signal.aborted) throw new Error("oauth_provider_timeout");
    if (error?.message?.startsWith("oauth_provider_")) throw error;
    throw new Error("oauth_provider_network_error");
  } finally {
    clearTimeout(timeout);
  }
}

/**
 * Fixed-endpoint OAuth code exchange and identity lookup.
 * Call only after the callback has consumed its owner-bound OAuth transaction.
 * Never accept provider URLs, owner IDs, or credentials from request input.
 */
export function createOAuthProviderAdapter(provider, {
  env = process.env,
  fetchImpl = globalThis.fetch,
} = {}) {
  const config = PROVIDERS[provider];
  if (!config) throw new TypeError("Unsupported OAuth provider");
  if (typeof fetchImpl !== "function") throw new TypeError("A fetch implementation is required");

  async function exchangeCode({ code, redirectUri, codeVerifier }) {
    requiredString(code, "OAuth authorization code");
    requiredString(redirectUri, "OAuth redirect URI");
    requiredString(codeVerifier, "PKCE verifier");
    const clientId = requiredString(env[config.clientIdEnv], config.clientIdEnv);
    const clientSecret = requiredString(env[config.clientSecretEnv], config.clientSecretEnv);
    if (!/^[A-Za-z0-9_-]{43,128}$/.test(codeVerifier)) throw new TypeError("Invalid PKCE verifier");

    const body = new URLSearchParams({
      client_id: clientId,
      client_secret: clientSecret,
      code,
      redirect_uri: redirectUri,
      code_verifier: codeVerifier,
      grant_type: "authorization_code",
    });
    const payload = await requestJson(fetchImpl, config.tokenUrl, {
      method: "POST",
      headers: { Accept: "application/json", "Content-Type": "application/x-www-form-urlencoded" },
      body,
    });
    if (typeof payload.access_token !== "string" || !payload.access_token ||
        (payload.token_type && payload.token_type.toLowerCase() !== "bearer") ||
        payload.error) {
      throw new Error("oauth_provider_token_exchange_failed");
    }
    return { accessToken: payload.access_token, refreshToken: typeof payload.refresh_token === "string" ? payload.refresh_token : null, tokenType: "Bearer", scope: payload.scope || "", expiresIn: Number.isFinite(payload.expires_in) ? payload.expires_in : null };
  }

  async function fetchVerifiedIdentity({ accessToken }) {
    requiredString(accessToken, "OAuth access token");
    const payload = await requestJson(fetchImpl, config.identityUrl, {
      method: "GET",
      headers: { Authorization: "Bearer " + accessToken, Accept: "application/json", ...config.identityHeaders },
    });

    if (provider === "github") {
      if (!Number.isSafeInteger(payload.id) || payload.id <= 0 ||
          typeof payload.login !== "string" || !payload.login.trim()) {
        throw new Error("oauth_provider_identity_invalid");
      }
      return {
        provider,
        subject: String(payload.id),
        ownerId: "github:" + payload.id,
        username: payload.login,
        email: typeof payload.email === "string" ? payload.email : null,
      };
    }

    if (typeof payload.sub !== "string" || !/^[A-Za-z0-9_-]{5,255}$/.test(payload.sub)) {
      throw new Error("oauth_provider_identity_invalid");
    }
    return {
      provider,
      subject: payload.sub,
      ownerId: "google:" + payload.sub,
      username: typeof payload.name === "string" ? payload.name : null,
      email: typeof payload.email === "string" ? payload.email : null,
      emailVerified: payload.email_verified === true,
    };
  }

  return Object.freeze({ provider, exchangeCode, fetchVerifiedIdentity });
}

/** Derive the only accepted callback URL from the server's configured public origin. */
export function getOAuthRedirectUri(provider, env = process.env) {
  if (!PROVIDERS[provider]) throw new TypeError("Unsupported OAuth provider");
  let base;
  try { base = new URL(requiredString(env.VEER_PUBLIC_URL, "VEER_PUBLIC_URL")); }
  catch { throw new TypeError("VEER_PUBLIC_URL must be a valid HTTPS origin"); }
  if (base.protocol !== "https:" || base.username || base.password ||
      (base.pathname !== "/" && base.pathname !== "") || base.search || base.hash) {
    throw new TypeError("VEER_PUBLIC_URL must be a bare HTTPS origin");
  }
  return base.origin + "/api/auth/" + provider + "/callback";
}

export function getOAuthProviderNames() {
  return Object.keys(PROVIDERS);
}
