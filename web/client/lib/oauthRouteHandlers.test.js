import test from "node:test";
import assert from "node:assert/strict";
import { buildOAuthAuthorizationUrl } from "./oauthRouteHandlers.js";

const common = {
  clientId: "client-id",
  redirectUri: "https://veer.example/api/auth/github/callback",
  state: "signed-state",
  codeChallenge: "A".repeat(43),
};

test("GitHub authorization URL pins provider endpoint, callback and PKCE S256", () => {
  const url = new URL(buildOAuthAuthorizationUrl("github", common));
  assert.equal(url.origin, "https://github.com");
  assert.equal(url.pathname, "/login/oauth/authorize");
  assert.equal(url.searchParams.get("redirect_uri"), common.redirectUri);
  assert.equal(url.searchParams.get("state"), common.state);
  assert.equal(url.searchParams.get("code_challenge"), common.codeChallenge);
  assert.equal(url.searchParams.get("code_challenge_method"), "S256");
  assert.equal(url.searchParams.get("scope"), "read:user user:email");
});

test("Google authorization URL requests OIDC identity and offline consent", () => {
  const url = new URL(buildOAuthAuthorizationUrl("google", {
    ...common,
    redirectUri: "https://veer.example/api/auth/google/callback",
  }));
  assert.equal(url.origin, "https://accounts.google.com");
  assert.equal(url.pathname, "/o/oauth2/v2/auth");
  assert.equal(url.searchParams.get("response_type"), "code");
  assert.equal(url.searchParams.get("scope"), "openid email profile");
  assert.equal(url.searchParams.get("access_type"), "offline");
  assert.equal(url.searchParams.get("prompt"), "consent");
  assert.equal(url.searchParams.get("code_challenge_method"), "S256");
});

test("authorization URL rejects unsupported providers and malformed PKCE", () => {
  assert.throws(() => buildOAuthAuthorizationUrl("claude", common), /Unsupported/);
  assert.throws(() => buildOAuthAuthorizationUrl("github", { ...common, codeChallenge: "weak" }), /Invalid/);
});
