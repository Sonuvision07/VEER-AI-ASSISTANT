# VEER Knowledge Brain setup

This guide configures the server-side services used by VEER's Knowledge Brain. It does not require putting API keys in browser code or committing secrets to Git.

## 1. Configure server environment variables

In the Vercel project dashboard, open **Settings → Environment Variables** and add the variables below for the environments where you intend to test VEER. After changing variables, redeploy the project so the server functions receive the updated values.

| Variable | Required | Purpose |
| --- | --- | --- |
| `VEER_CLOUD_API_TOKEN` | Yes | Private bearer token used by the Knowledge Brain and cloud APIs. Use a randomly generated value with at least 32 characters. |
| `DATABASE_URL` or `POSTGRES_URL` | Yes | Connection URL for a compatible PostgreSQL database. |
| `GEMINI_API_KEY` | At least one provider | Gemini provider key. |
| `GROQ_API_KEY` | At least one provider | Groq provider key. |
| `OPENROUTER_API_KEY` | At least one provider | OpenRouter provider key. |
| `VEER_CLOUD_OWNER_ID` | No | Optional owner namespace; defaults to `primary`. |

Configure one or more AI providers. Provider keys are server-only environment variables; never use a `VITE_` or other public/frontend prefix for them.

Generate a strong token locally with a cryptographically secure generator, for example:

```sh
openssl rand -hex 32
```

Copy the generated token directly into the Vercel environment variable and VEER Settings. Do not paste it into chat, source files, issue comments, or commit history. If it is exposed, rotate it in the server environment and update the value in VEER Settings.

## 2. Configure the database

Use a PostgreSQL-compatible database and put its connection URL in `DATABASE_URL` (or `POSTGRES_URL`). Keep the URL private. VEER creates its Knowledge Brain and cloud-task tables when the corresponding server features first use them; the health endpoint currently checks database connectivity with a simple query, not whether every application table or permission is ready.

## 3. Enter the token in VEER

1. Open the deployed VEER application.
2. Open **VEER Settings**.
3. Enable **Use VEER Knowledge Brain** when you want to use that mode.
4. Paste the same `VEER_CLOUD_API_TOKEN` value into **Cloud access token**.
5. Select **Check Knowledge Brain connection**.

The browser keeps this token in page memory only; it is cleared when the page reloads. The token is sent to your VEER server over HTTPS for authenticated requests.

## 4. Understand the health result

- **Database: ready** means the configured database accepted the health query.
- **Cloud authentication: configured** means the server has a token of the minimum required length. It does not prove that the token entered in the browser matches it.
- **AI providers** lists provider environment variables that are present. It does not prove a provider key is valid, funded, or within its free quota.
- **Knowledge Brain ready** means the health endpoint's basic checks passed. It is not an end-to-end answer-generation test.

If a check fails, confirm the variable name, environment scope (Preview/Production), and that a new deployment was made after editing environment variables. Never share secret values when asking for help.

## 5. Security notes

- Keep provider keys and the cloud token on the server.
- Do not commit `.env` files or secrets.
- Use HTTPS for the deployed application.
- Use a unique, high-entropy cloud token and rotate it if exposed.
- Free provider quotas and database plans can change; check each provider's current terms and usage limits.


## 6. Test live AI provider connectivity

In **VEER Settings**, use **Test live AI provider** after entering the cloud token. This sends a small real request from the server to the configured provider chain (Gemini, then Groq, then OpenRouter according to the configured order). The result reports which provider responded and whether fallback was used; it does not return API keys.

This is a live provider request, so it may consume provider quota and can incur usage charges depending on the provider, model, and account. A successful connectivity check confirms that a provider responded at test time; it does not guarantee future availability, answer quality, or unlimited free usage.