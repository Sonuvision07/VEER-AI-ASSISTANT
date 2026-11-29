import { createServer, IncomingMessage, ServerResponse } from "node:http";
import { URL } from "node:url";
import { validateInput, allowedImage } from "./validation.js";
import { createPasswordVerifier, verifyPassword, createSessionToken, readCookie, sessionCookie, clearSessionCookie, isAllowedOrigin } from "./auth.js";
import { storeOwnerSession, revokeOwnerSession, sessionExpiry, OWNER_SESSION_MAX_AGE_SECONDS } from "./sessionStore.js";
import { resolveOwnerContext, isOwnerMutationOriginAllowed } from "./ownerContext.js";
import { ownerKnowledgeWritesAllowed } from "./knowledgeAccess.js";
import { resolveKnowledgeRouteAccess } from "./knowledgeRouteAuth.js";
import { configuredProvidersWithVault, providerVaultHealth, selectedProvider, providerFallbackOrder, streamCompatibleProvider, streamGeminiProvider } from "./providers.js";
import { searchWeb, searchKnowledge, saveKnowledgeItem, validKnowledgeToken, shouldSearchWeb, buildRetrievedContext, listKnowledgeForReview, updateKnowledgeVerification, manageKnowledge, autoLearnCandidates, getKnowledgeQualityReport, getKnowledgeSourceComparison, saveOwnerKnowledgeItem, searchOwnerKnowledge, listOwnerKnowledgeForReview, manageOwnerKnowledge, updateOwnerKnowledgeVerification, getOwnerKnowledgeQualityReport, getOwnerKnowledgeSourceComparison } from "./knowledge.js";

const port = Number(process.env.PORT || 8787);
const origin = process.env.CLIENT_ORIGIN || "http://localhost:5173";
const model = process.env.GEMINI_MODEL || "gemini-2.5-flash";
const limit = 12 * 1024 * 1024;
const rate = new Map<string, { start: number; count: number }>();
// Owner Knowledge writes stay disabled until migration 002 is applied and verified.
const ownerKnowledgeWritesEnabled = process.env.VEER_OWNER_KNOWLEDGE_WRITES_ENABLED === "true";

function json(res: ServerResponse, status: number, data: unknown) {
  res.writeHead(status, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
  res.end(JSON.stringify(data));
}
async function body(req: IncomingMessage) {
  const chunks: Buffer[] = []; let size = 0;
  for await (const chunk of req) {
    const b = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk); size += b.length;
    if (size > limit) throw Error("Request exceeds 12 MB");
    chunks.push(b);
  }
  return JSON.parse(Buffer.concat(chunks).toString("utf8")) as {
    prompt?: string; messages?: Array<{ role: string; content: string }>;
    attachments?: Array<{ mimeType: string; data: string }>;
    preferences?: { style?: string; length?: string; language?: string; beginnerMode?: boolean }; provider?: "gemini"|"groq"|"openrouter"|"openai"|"xai";
    title?: string; content?: string; sourceUrl?: string; sourceName?: string; webSearch?: boolean; autoLearn?: boolean; knowledgeId?: string; verificationStatus?: "verified"|"rejected";
  };
}
const server = createServer(async (req, res) => {
  const url = new URL(req.url || "/", "http://localhost");
  res.setHeader("Access-Control-Allow-Origin", origin);
  res.setHeader("Vary", "Origin");
  res.setHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
  res.setHeader("Access-Control-Allow-Credentials", "true");
  if (req.method === "OPTIONS") { res.writeHead(204); res.end(); return; }
  if (req.method === "POST" && url.pathname === "/api/auth/login") {
    const loginNow = Date.now();
    const loginIp = req.socket.remoteAddress || "unknown";
    if (rate.size > 1000) {
      for (const [key, value] of rate) {
        if (loginNow - value.start > 15 * 60 * 1000) rate.delete(key);
      }
    }
    const loginKey = "login:" + loginIp;
    if (!rate.has(loginKey) && rate.size >= 5000) {
      json(res, 503, { error: "Login is temporarily unavailable. Try again later." }); return;
    }
    const loginBucket = rate.get(loginKey) || { start: loginNow, count: 0 };
    if (loginNow - loginBucket.start > 15 * 60 * 1000) { loginBucket.start = loginNow; loginBucket.count = 0; }
    loginBucket.count++; rate.set(loginKey, loginBucket);
    if (loginBucket.count > 8) { json(res, 429, { error: "Too many login attempts. Try again later." }); return; }
    if (!isAllowedOrigin(req.headers.origin, origin)) { json(res, 403, { error: "Request origin is not allowed." }); return; }
    const verifier = process.env.VEER_OWNER_PASSWORD_HASH || "";
    if (!verifier || !(process.env.DATABASE_URL || process.env.POSTGRES_URL)) {
      json(res, 503, { error: "Owner authentication is not configured on this server." }); return;
    }
    let input: Awaited<ReturnType<typeof body>>;
    try {
      input = await body(req);
    } catch {
      json(res, 400, { error: "Invalid JSON login request." }); return;
    }
    const password = (input as unknown as { password?: unknown }).password;
    let valid = false;
    try {
      valid = typeof password === "string" && await verifyPassword(password, verifier);
    } catch {
      json(res, 503, { error: "Owner authentication is temporarily unavailable." }); return;
    }
    if (!valid) { json(res, 401, { error: "Invalid login credentials." }); return; }
    try {
      const token = createSessionToken();
      const expiresAt = sessionExpiry();
      await storeOwnerSession(token, expiresAt);
      const secure = new URL(origin).protocol === "https:";
      res.setHeader("Set-Cookie", sessionCookie(token, secure, OWNER_SESSION_MAX_AGE_SECONDS));
      json(res, 200, { authenticated: true, expiresAt: expiresAt.toISOString() }); return;
    } catch {
      json(res, 503, { error: "Session storage is temporarily unavailable." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/auth/session") {
    try {
      const session = await resolveOwnerContext(req.headers.cookie);
      json(res, 200, session ? { authenticated: true, expiresAt: session.expiresAt.toISOString() } : { authenticated: false });
      return;
    } catch {
      json(res, 503, { error: "Session storage is unavailable." }); return;
    }
  }
  if (req.method === "POST" && url.pathname === "/api/auth/logout") {
    if (!isAllowedOrigin(req.headers.origin, origin)) { json(res, 403, { error: "Request origin is not allowed." }); return; }
    const token = readCookie(req.headers.cookie, "veer_session");
    try {
      if (token) await revokeOwnerSession(token);
      const secure = new URL(origin).protocol === "https:";
      res.setHeader("Set-Cookie", clearSessionCookie(secure));
      json(res, 200, { authenticated: false }); return;
    } catch {
      json(res, 503, { error: "Could not revoke the current session." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/search") {
    const query = url.searchParams.get("q") || "";
    try {
      const results = await searchWeb(query, AbortSignal.timeout(15000));
      json(res, 200, { query: query.slice(0, 300), results }); return;
    } catch (error) {
      json(res, 502, { error: error instanceof Error ? error.message : "Web search failed." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/search") {
    try {
      const access = await resolveKnowledgeRouteAccess(req.headers.cookie, req.headers.authorization, undefined, validKnowledgeToken);
      const owner = access?.scope === "owner" ? access.owner : null;
      if (owner) {
        const items = await searchOwnerKnowledge(owner.ownerId, url.searchParams.get("q") || "");
        json(res, 200, { items, scope: "owner" }); return;
      }
      if (access?.scope !== "legacy-admin") { json(res, 401, { error: "Owner login or administrator bearer token is required." }); return; }
      const items = await searchKnowledge(url.searchParams.get("q") || "");
      json(res, 200, { items, scope: "legacy-admin" }); return;
    } catch (error) {
      json(res, 503, { error: error instanceof Error ? error.message : "Knowledge search failed." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/manage") {
    try {
      const access = await resolveKnowledgeRouteAccess(req.headers.cookie, req.headers.authorization, undefined, validKnowledgeToken);
      const owner = access?.scope === "owner" ? access.owner : null;
      const status = url.searchParams.get("status") || "all";
      if (!["all", "unverified", "verified", "rejected"].includes(status)) { json(res, 400, { error: "Invalid status filter." }); return; }
      const filters = { query: url.searchParams.get("q") || "", status: status as "all"|"unverified"|"verified"|"rejected", limit: 40 };
      if (owner) {
        const items = await manageOwnerKnowledge(owner.ownerId, filters);
        json(res, 200, { items, status, scope: "owner" }); return;
      }
      if (access?.scope !== "legacy-admin") { json(res, 401, { error: "Owner login or administrator bearer token is required." }); return; }
      const items = await manageKnowledge(filters);
      json(res, 200, { items, status, scope: "legacy-admin" }); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Knowledge management search failed." }); return; }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/compare") {
    try {
      const access = await resolveKnowledgeRouteAccess(req.headers.cookie, req.headers.authorization, undefined, validKnowledgeToken);
      const owner = access?.scope === "owner" ? access.owner : null;
      if (!owner && access?.scope !== "legacy-admin") { json(res, 401, { error: "Owner login or administrator bearer token is required." }); return; }
      const comparisons = owner ? await getOwnerKnowledgeSourceComparison(owner.ownerId) : await getKnowledgeSourceComparison();
      json(res, 200, { comparisons, scope: owner ? "owner" : "legacy-admin", note: "Source count is a comparison aid, not proof of accuracy." }); return;
    } catch (error) {
      json(res, 503, { error: error instanceof Error ? error.message : "Knowledge source comparison failed." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/quality") {
    try {
      const access = await resolveKnowledgeRouteAccess(req.headers.cookie, req.headers.authorization, undefined, validKnowledgeToken);
      const owner = access?.scope === "owner" ? access.owner : null;
      if (!owner && access?.scope !== "legacy-admin") { json(res, 401, { error: "Owner login or administrator bearer token is required." }); return; }
      const report = owner ? await getOwnerKnowledgeQualityReport(owner.ownerId) : await getKnowledgeQualityReport();
      json(res, 200, { ...report, scope: owner ? "owner" : "legacy-admin" }); return;
    } catch (error) {
      json(res, 503, { error: error instanceof Error ? error.message : "Knowledge quality report failed." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/review") {
    try {
      const access = await resolveKnowledgeRouteAccess(req.headers.cookie, req.headers.authorization, undefined, validKnowledgeToken);
      const owner = access?.scope === "owner" ? access.owner : null;
      if (owner) {
        const items = await listOwnerKnowledgeForReview(owner.ownerId);
        json(res, 200, { items, scope: "owner" }); return;
      }
      if (access?.scope !== "legacy-admin") { json(res, 401, { error: "Owner login or administrator bearer token is required." }); return; }
      const items = await listKnowledgeForReview();
      json(res, 200, { items, scope: "legacy-admin" }); return;
    } catch (error) { json(res, 503, { error: error instanceof Error ? error.message : "Knowledge review failed." }); return; }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/review") {
    try {
      const access = await resolveKnowledgeRouteAccess(req.headers.cookie, req.headers.authorization, undefined, validKnowledgeToken);
      const owner = access?.scope === "owner" ? access.owner : null;
      if (!isOwnerMutationOriginAllowed(owner, req.headers.origin, origin, isAllowedOrigin)) { json(res, 403, { error: "Request origin is not allowed." }); return; }
      if (!owner && access?.scope !== "legacy-admin") { json(res, 401, { error: "Owner login or administrator bearer token is required." }); return; }
      if (owner && !ownerKnowledgeWritesAllowed(owner.ownerId, ownerKnowledgeWritesEnabled)) {
        json(res, 503, { error: "Owner Knowledge writes are disabled until the owner-scoped database migration is applied and verified." }); return;
      }
      const input = await body(req);
      if (typeof input.knowledgeId !== "string" || (input.verificationStatus !== "verified" && input.verificationStatus !== "rejected")) {
        json(res, 400, { error: "Provide knowledgeId and verificationStatus (verified or rejected)." }); return;
      }
      const item = owner
        ? await updateOwnerKnowledgeVerification(owner.ownerId, input.knowledgeId, input.verificationStatus)
        : await updateKnowledgeVerification(input.knowledgeId, input.verificationStatus);
      if (!item) { json(res, 404, { error: "Unverified knowledge item not found." }); return; }
      json(res, 200, { item, scope: owner ? "owner" : "legacy-admin" }); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Could not update knowledge status." }); return; }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/learn") {
    try {
      const access = await resolveKnowledgeRouteAccess(req.headers.cookie, req.headers.authorization, undefined, validKnowledgeToken);
      const owner = access?.scope === "owner" ? access.owner : null;
      if (!isOwnerMutationOriginAllowed(owner, req.headers.origin, origin, isAllowedOrigin)) { json(res, 403, { error: "Request origin is not allowed." }); return; }
      if (!owner && access?.scope !== "legacy-admin") { json(res, 401, { error: "Owner login or administrator bearer token is required to save knowledge." }); return; }
      if (owner && !ownerKnowledgeWritesEnabled) { json(res, 503, { error: "Owner Knowledge writes are disabled until the owner-scoped database migration is applied and verified." }); return; }
      const input = await body(req);
      if (!input.title || !input.content || !input.sourceUrl || !input.sourceName) {
        json(res, 400, { error: "title, content, sourceUrl, and sourceName are required." }); return;
      }
      const record = { title: input.title, content: input.content, sourceUrl: input.sourceUrl, sourceName: input.sourceName };
      const item = owner ? await saveOwnerKnowledgeItem(owner.ownerId, record) : await saveKnowledgeItem(record);
      json(res, 201, { item, scope: owner ? "owner" : "legacy-admin", note: "Saved as unverified source material. Verify it against reliable independent sources before treating it as fact." }); return;
    } catch (error) {
      json(res, 400, { error: error instanceof Error ? error.message : "Knowledge item could not be saved." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/health") {
    const ownerContext = await resolveOwnerContext(req.headers.cookie).catch(() => null);
    const providers = await configuredProvidersWithVault(ownerContext?.ownerId);
    const active = selectedProvider(providers);
    const vault = await providerVaultHealth(ownerContext?.ownerId);
    json(res, 200, { ok: true, model: active?.model || model, aiConfigured: providers.length > 0, activeProvider: active?.id || null, configuredProviders: providers.map(p => p.id), vault }); return;
  }
  if (req.method !== "POST" || url.pathname !== "/api/chat") { json(res, 404, { error: "Route not found" }); return; }
  const ip = req.socket.remoteAddress || "unknown", now = Date.now(), bucket = rate.get(ip) || { start: now, count: 0 };
  if (now - bucket.start > 60000) { bucket.start = now; bucket.count = 0; }
  bucket.count++; rate.set(ip, bucket);
  if (rate.size > 1000) { for (const [key, value] of rate) if (now - value.start > 10 * 60 * 1000) rate.delete(key); if (rate.size > 2000) rate.clear(); }
  if (bucket.count > 20) { json(res, 429, { error: "Too many requests. Please wait a minute and try again." }); return; }
  if (!/^application\/json(?:\s*;|$)/i.test(req.headers["content-type"] || "")) { json(res, 415, { error: "Content-Type must be application/json." }); return; }
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 90000);
  let disconnected = false;
  res.on("close", () => { if (!res.writableEnded) { disconnected = true; controller.abort(); } });
  try {
    const input = await body(req);
    if (!validateInput(input)) {
      json(res, 400, { error: "Invalid request. Prompt limit is 100,000 characters and history limit is 30 messages." }); return;
    }
    // Saved provider credentials are available only to a validated owner session.
    // Public chat can still use explicitly configured server environment providers.
    const ownerContext = await resolveOwnerContext(req.headers.cookie).catch(() => null);
    const availableProviders = await configuredProvidersWithVault(ownerContext?.ownerId);
    const explicitProvider = input.provider ? availableProviders.find(p => p.id === input.provider) : undefined;
    if (input.provider && !explicitProvider) { json(res, 503, { error: "Selected AI provider is not configured on the server." }); return; }
    const providerOrder = input.provider
      ? [explicitProvider!]
      : providerFallbackOrder(availableProviders);
    if (!providerOrder.length) { json(res, 503, { error: "No AI provider is configured. Add a provider API key to the server environment." }); return; }
    const parts: Array<Record<string, unknown>> = [{ text: input.prompt }];
    for (const file of (input.attachments || []).slice(0, 4)) {
      if (allowedImage(file.mimeType, file.data))
        parts.push({ inline_data: { mime_type: file.mimeType, data: file.data } });
    }
    const contents: Array<{ role: "user" | "model"; parts: Array<Record<string, unknown>> }> =
      (input.messages ?? []).slice(-20).map(m => ({ role: m.role === "assistant" ? "model" : "user", parts: [{ text: m.content.slice(0, 12000) }] }));
    if (!contents.length) contents.push({ role: "user", parts });
    else contents[contents.length - 1] = { role: "user", parts };
    // Retrieve saved notes on each normal chat; only call external search for current or explicitly requested topics.
    const wantsWeb = shouldSearchWeb(input.prompt || "", input.webSearch === true);
    const hasDatabase = Boolean(process.env.DATABASE_URL || process.env.POSTGRES_URL);
    // Owner sessions access only their own Knowledge records. The admin bearer token remains
    // a separate legacy/admin path and is never treated as an owner identity.
    const sharedKnowledgeAccess = hasDatabase && validKnowledgeToken(req.headers.authorization);
    const ownerKnowledgeAccess = hasDatabase && Boolean(ownerContext);
    const knowledgeQuery = (input.prompt || "").slice(0, 200);
    const savedKnowledgeTask = ownerKnowledgeAccess
      ? searchOwnerKnowledge(ownerContext!.ownerId, knowledgeQuery).catch(() => [])
      : sharedKnowledgeAccess ? searchKnowledge(knowledgeQuery).catch(() => []) : Promise.resolve([]);
    const webSearchTask = wantsWeb
      ? searchWeb(input.prompt || "", AbortSignal.any([controller.signal, AbortSignal.timeout(12000)])).catch(() => [])
      : Promise.resolve([]);
    const [savedKnowledge, webResults] = await Promise.all([savedKnowledgeTask, webSearchTask]);
    // Learning remains opt-in at both user and server levels. Owner sessions write only to
    // their own namespace; the legacy bearer token can write only to the admin namespace.
    const learnableResults = autoLearnCandidates(webResults, (ownerKnowledgeWritesAllowed(ownerContext?.ownerId, ownerKnowledgeWritesEnabled) || sharedKnowledgeAccess) && input.webSearch === true && input.autoLearn === true, process.env.VEER_AUTO_LEARN === "true");
    if (learnableResults.length) {
      await Promise.allSettled(learnableResults.map(item => ownerKnowledgeAccess
        ? saveOwnerKnowledgeItem(ownerContext!.ownerId, { title: item.title, content: item.snippet, sourceUrl: item.url, sourceName: item.source })
        : saveKnowledgeItem({ title: item.title, content: item.snippet, sourceUrl: item.url, sourceName: item.source })));
    }
    const retrievedContext = buildRetrievedContext(savedKnowledge, webResults);
    const sourceRefs = [
      ...savedKnowledge.slice(0, 5).map(item => ({ title: String(item.title || "Saved knowledge").slice(0, 200), url: String(item.source_url || ""), kind: "saved" as const, status: String(item.verification_status || "unverified") })),
      ...webResults.slice(0, 6).map(item => ({ title: item.title.slice(0, 200), url: item.url, kind: "web" as const }))
    ].filter(item => { try { const parsed = new URL(item.url); return parsed.protocol === "https:" || parsed.protocol === "http:"; } catch { return false; } });
    const preferences = input.preferences ?? {};
    const styleGuide = preferences.style === "friendly" ? "Use a warm, friendly and respectful tone." : preferences.style === "professional" ? "Use a clear, professional and neutral tone." : "Use a natural, balanced tone.";
    const lengthGuide = preferences.length === "short" ? "Keep answers concise and focus on essentials." : preferences.length === "detailed" ? "Give thorough explanations with useful context and steps." : "Use a balanced level of detail.";
    const languageGuide = preferences.language === "hindi" ? "Reply in Hindi." : preferences.language === "hinglish" ? "Reply in natural Hinglish using Roman Hindi where suitable." : preferences.language === "english" ? "Reply in English." : "Match the language used by the user.";
    const beginnerGuide = preferences.beginnerMode === false ? "Do not simplify unnecessarily; match the user's level." : "Assume the user may be a beginner: explain simply, define technical terms, and use steps when helpful.";
    const systemInstruction = "You are VEER, a helpful personal AI. " + [styleGuide, lengthGuide, languageGuide, beginnerGuide, "Be honest about limitations; never fake actions. Never initiate payments, transfers, purchases, messages or other consequential actions without explicit user confirmation and an authorized integration."].join(" ") + retrievedContext;
    const maxOutputTokens = preferences.length === "short" ? 1024 : preferences.length === "detailed" ? 3072 : 2048;
    const compatibleMessages = (input.messages ?? []).slice(-20).map((message, index, all) => ({
      role: message.role === "assistant" ? "assistant" as const : "user" as const,
      content: index === all.length - 1 ? input.prompt!.slice(0, 100000) : message.content.slice(0, 12000)
    }));
    if (!compatibleMessages.length) compatibleMessages.push({ role: "user", content: input.prompt!.slice(0, 100000) });
    if ((input.attachments || []).length && !providerOrder.some(provider => provider.id === "gemini")) {
      json(res, 400, { error: "Image attachments currently require Gemini. Configure Gemini to use image input." }); return;
    }
    let emittedText = false;
    let completed = false;
    if (sourceRefs.length) {
      res.writeHead(200, { "Content-Type": "text/event-stream; charset=utf-8", "Cache-Control": "no-cache, no-transform", "Connection": "keep-alive" });
      res.write("data: " + JSON.stringify({ sources: sourceRefs }) + "\n\n");
    }
    for (const candidate of providerOrder) {
      if ((input.attachments || []).length && candidate.id !== "gemini") continue;
      try {
        const onText = (chunk: string) => {
          if (!chunk || disconnected || res.destroyed) return;
          if (!res.headersSent) res.writeHead(200, { "Content-Type": "text/event-stream; charset=utf-8", "Cache-Control": "no-cache, no-transform", "Connection": "keep-alive" });
          emittedText = true;
          res.write("data: " + JSON.stringify({ text: chunk }) + "\n\n");
        };
        if (candidate.id === "gemini") {
          await streamGeminiProvider(candidate, systemInstruction, contents, maxOutputTokens, controller.signal, onText);
        } else {
          await streamCompatibleProvider(candidate, systemInstruction,
            compatibleMessages, maxOutputTokens, controller.signal, onText);
        }
        completed = true;
        break;
      } catch (error) {
        // Once tokens have reached the client, switching providers would mix two answers.
        if (emittedText || controller.signal.aborted) break;
      }
    }
    if (!disconnected && !res.destroyed) {
      if (!completed) {
        if (!res.headersSent) json(res, 502, { error: "All configured AI providers failed. Check provider keys, quotas, and availability." });
        else { res.write("data: " + JSON.stringify({ error: "AI provider stream was interrupted." }) + "\n\n"); res.end(); }
      } else {
        if (!res.headersSent) res.writeHead(200, { "Content-Type": "text/event-stream; charset=utf-8", "Cache-Control": "no-cache, no-transform", "Connection": "keep-alive" });
        res.write("data: [DONE]\n\n"); res.end();
      }
    }
  } catch (e) {
    if (!res.headersSent && !res.destroyed) json(res, controller.signal.aborted ? 504 : 400, { error: controller.signal.aborted ? "Request timed out or was cancelled." : e instanceof Error ? e.message : "Invalid request" });
    else if (!res.destroyed) res.end();
  } finally { clearTimeout(timeout); }
});
server.listen(port, "0.0.0.0", () => process.stdout.write("VEER API listening on " + port + "\n"));
