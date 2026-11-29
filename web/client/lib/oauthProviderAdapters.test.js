import test from "node:test";
import assert from "node:assert/strict";
import { createOAuthProviderAdapter, getOAuthProviderNames, getOAuthRedirectUri } from "./oauthProviderAdapters.js";

const env = {
  GITHUB_CLIENT_ID: "github-client-id",
  GITHUB_CLIENT_SECRET: "github-client-secret",
  GOOGLE_CLIENT_ID: "google-client-id",
  GOOGLE_CLIENT_SECRET: "google-client-secret",
};
const verifier = "a".repeat(43);
function response(payload, status = 200) {
  return { ok: status >= 200 && status < 300, status, json: async () => payload };
}

test("only GitHub and Google fixed adapters are exposed", () => {
  assert.deepEqual(getOAuthProviderNames(), ["github", "google"]);
  assert.throws(() => createOAuthProviderAdapter("custom"), /Unsupported/);
});

test("GitHub code exchange uses fixed endpoint, PKCE and server credentials", async () => {
  let call;
  const adapter = createOAuthProviderAdapter("github", {
    env,
    fetchImpl: async (url, options) => {
      call = { url, options };
      return response({ access_token: "gho_private_token", token_type: "bearer", scope: "read:user" });
    },
  });
  const token = await adapter.exchangeCode({
    code: "one-time-code",
    redirectUri: "https://veer.example/api/auth/github/callback",
    codeVerifier: verifier,
  });
  assert.equal(call.url, "https://github.com/login/oauth/access_token");
  assert.equal(call.options.redirect, "error");
  assert.equal(call.options.body.get("code_verifier"), verifier);
  assert.equal(call.options.body.get("client_secret"), env.GITHUB_CLIENT_SECRET);
  assert.deepEqual(token, { accessToken: "gho_private_token", refreshToken: null, tokenType: "Bearer", scope: "read:user", expiresIn: null });
});

test("Google identity uses immutable subject, not email, as owner identity", async () => {
  let call;
  const adapter = createOAuthProviderAdapter("google", {
    env,
    fetchImpl: async (url, options) => {
      call = { url, options };
      return response({ sub: "109876543210987654321", email: "person@example.com", email_verified: true, name: "Person" });
    },
  });
  const identity = await adapter.fetchVerifiedIdentity({ accessToken: "google-token" });
  assert.equal(call.url, "https://openidconnect.googleapis.com/v1/userinfo");
  assert.equal(call.options.headers.Authorization, "Bearer google-token");
  assert.equal(identity.ownerId, "google:109876543210987654321");
  assert.equal(identity.email, "person@example.com");
  assert.equal(identity.emailVerified, true);
});

test("GitHub identity uses numeric provider ID, not username or email", async () => {
  const adapter = createOAuthProviderAdapter("github", {
    env,
    fetchImpl: async () => response({ id: 12345, login: "veer-user", email: null }),
  });
  const identity = await adapter.fetchVerifiedIdentity({ accessToken: "github-token" });
  assert.equal(identity.ownerId, "github:12345");
  assert.equal(identity.username, "veer-user");
  assert.equal(identity.email, null);
});

test("missing credentials and malformed PKCE are rejected before network calls", async () => {
  let calls = 0;
  const adapter = createOAuthProviderAdapter("google", {
    env: {},
    fetchImpl: async () => { calls += 1; return response({}); },
  });
  await assert.rejects(adapter.exchangeCode({
    code: "code", redirectUri: "https://veer.example/callback", codeVerifier: verifier,
  }), /GOOGLE_CLIENT_ID/);
  const configured = createOAuthProviderAdapter("google", { env, fetchImpl: async () => { calls += 1; return response({}); } });
  await assert.rejects(configured.exchangeCode({
    code: "code", redirectUri: "https://veer.example/callback", codeVerifier: "bad",
  }), /PKCE/);
  assert.equal(calls, 0);
});

test("provider errors, invalid token responses and invalid identities fail closed", async () => {
  const failing = createOAuthProviderAdapter("github", { env, fetchImpl: async () => response({ error: "bad_verification_code" }) });
  await assert.rejects(failing.exchangeCode({
    code: "bad", redirectUri: "https://veer.example/callback", codeVerifier: verifier,
  }), /token_exchange_failed/);
  const invalidIdentity = createOAuthProviderAdapter("github", { env, fetchImpl: async () => response({ id: "123", login: "user" }) });
  await assert.rejects(invalidIdentity.fetchVerifiedIdentity({ accessToken: "token" }), /identity_invalid/);
  const httpError = createOAuthProviderAdapter("google", { env, fetchImpl: async () => response({ error: "invalid_client" }, 401) });
  await assert.rejects(httpError.fetchVerifiedIdentity({ accessToken: "token" }), /http_401/);
});

test("redirect URI is fixed to the configured HTTPS origin", () => {
  assert.equal(getOAuthRedirectUri("github", { VEER_PUBLIC_URL: "https://veer.example" }), "https://veer.example/api/auth/github/callback");
  assert.throws(() => getOAuthRedirectUri("google", { VEER_PUBLIC_URL: "http://veer.example" }), /HTTPS origin/);
  assert.throws(() => getOAuthRedirectUri("google", { VEER_PUBLIC_URL: "https://veer.example/attacker" }), /bare HTTPS origin/);
});
