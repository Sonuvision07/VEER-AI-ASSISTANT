import { createServer, IncomingMessage, ServerResponse } from "node:http";
import { URL } from "node:url";
import { verifyPassword, createSessionToken, readCookie, sessionCookie, clearSessionCookie, isAllowedOrigin } from "./auth.js";
import { storeOwnerSession, revokeOwnerSession, sessionExpiry, OWNER_SESSION_MAX_AGE_SECONDS } from "./sessionStore.js";
import { resolveOwnerContext } from "./ownerContext.js";
import { validateInput, allowedImage } from "./validation.js";
import { configuredProvidersWithVault, providerVaultHealth, selectedProvider, providerFallbackOrder, streamCompatibleProvider, streamGeminiProvider } from "./providers.js";
import { searchWeb, searchKnowledge, saveKnowledgeItem, validKnowledgeToken, shouldSearchWeb, buildRetrievedContext, listKnowledgeForReview, updateKnowledgeVerification, manageKnowledge, autoLearnCandidates, getKnowledgeQualityReport, getKnowledgeSourceComparison, getKnowledgeContradictions, getKnowledgeUpdateCandidates, refreshKnowledgeItem, claimDueKnowledgeItems, recordKnowledgeRefreshFailure, getKnowledgeBackupPage, restoreKnowledgeBackupItems, getKnowledgeDuplicateCandidates, markKnowledgeDuplicate, listKnowledgeDuplicateLinks, previewKnowledgeBackupItems, restoreKnowledgeDuplicateLinks, unlinkKnowledgeDuplicate, verifyKnowledgeBackupChecksum, recordKnowledgeRestoreAudit, listKnowledgeRestoreAudits, recordKnowledgeRestoreBatch, listKnowledgeRestoreBatches, summarizeKnowledgeRestoreProgress } from "./knowledge.js";

const port = Number(process.env.PORT || 8787);
const origin = process.env.CLIENT_ORIGIN || "http://localhost:5173";
const model = process.env.GEMINI_MODEL || "gemini-2.5-flash";
const limit = 12 * 1024 * 1024;
const rate = new Map<string, { start: number; count: number }>();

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
    try { input = await body(req); }
    catch { json(res, 400, { error: "Invalid JSON login request." }); return; }
    const password = (input as unknown as { password?: unknown }).password;
    let valid = false;
    try { valid = typeof password === "string" && await verifyPassword(password, verifier); }
    catch { json(res, 503, { error: "Owner authentication is temporarily unavailable." }); return; }
    if (!valid) { json(res, 401, { error: "Invalid login credentials." }); return; }
    try {
      const token = createSessionToken();
      const expiresAt = sessionExpiry();
      await storeOwnerSession(token, expiresAt);
      const secure = new URL(origin).protocol === "https:";
      res.setHeader("Set-Cookie", sessionCookie(token, secure, OWNER_SESSION_MAX_AGE_SECONDS));
      json(res, 200, { authenticated: true, expiresAt: expiresAt.toISOString() }); return;
    } catch { json(res, 503, { error: "Session storage is temporarily unavailable." }); return; }
  }
  if (req.method === "GET" && url.pathname === "/api/auth/session") {
    try {
      const session = await resolveOwnerContext(req.headers.cookie);
      json(res, 200, session ? { authenticated: true, expiresAt: session.expiresAt.toISOString() } : { authenticated: false });
      return;
    } catch { json(res, 503, { error: "Session storage is unavailable." }); return; }
  }
  if (req.method === "POST" && url.pathname === "/api/auth/logout") {
    if (!isAllowedOrigin(req.headers.origin, origin)) { json(res, 403, { error: "Request origin is not allowed." }); return; }
    const token = readCookie(req.headers.cookie, "veer_session");
    try {
      if (token) await revokeOwnerSession(token);
      const secure = new URL(origin).protocol === "https:";
      res.setHeader("Set-Cookie", clearSessionCookie(secure));
      json(res, 200, { authenticated: false }); return;
    } catch { json(res, 503, { error: "Could not revoke the current session." }); return; }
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
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const items = await searchKnowledge(url.searchParams.get("q") || "");
      json(res, 200, { items }); return;
    } catch (error) {
      json(res, 503, { error: error instanceof Error ? error.message : "Knowledge search failed." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/manage") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const status = url.searchParams.get("status") || "all";
      if (!["all", "unverified", "verified", "rejected"].includes(status)) { json(res, 400, { error: "Invalid status filter." }); return; }
      const items = await manageKnowledge({ query: url.searchParams.get("q") || "", status: status as "all"|"unverified"|"verified"|"rejected", limit: 40 });
      json(res, 200, { items, status }); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Knowledge management search failed." }); return; }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/compare") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const comparisons = await getKnowledgeSourceComparison();
      json(res, 200, { comparisons, note: "Source count is a comparison aid, not proof of accuracy." }); return;
    } catch (error) {
      json(res, 503, { error: error instanceof Error ? error.message : "Knowledge source comparison failed." }); return;
    }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/monitor") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const due = await claimDueKnowledgeItems(5);
      const results = await Promise.all(due.map(async (item:any) => {
        try {
          const result = await refreshKnowledgeItem(String(item.id));
          return { id:item.id, title:item.title, status:"checked", discovered:result?.discovered ?? 0 };
        } catch {
          await recordKnowledgeRefreshFailure(String(item.id));
          return { id:item.id, title:item.title, status:"retry_scheduled" };
        }
      }));
      json(res, 200, { checked:results.length, results, note:"New discoveries remain unverified. Existing records are never overwritten. At most five due records are processed per request." }); return;
    } catch (error) {
      json(res, 503, { error:error instanceof Error ? error.message : "Knowledge monitoring failed." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/updates") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const updates = await getKnowledgeUpdateCandidates();
      json(res, 200, { updates, policy: "Newer unverified records with matching normalized titles are shown as update candidates. Previous records remain unchanged; verify dates, context, and original sources before approving." }); return;
    } catch (error) {
      json(res, 503, { error: error instanceof Error ? error.message : "Knowledge update scan failed." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/backup") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const offset = Number(url.searchParams.get("offset") || 0);
      const limit = Number(url.searchParams.get("limit") || 500);
      if (!Number.isInteger(offset) || offset < 0 || !Number.isInteger(limit) || limit < 1 || limit > 500) { json(res, 400, { error: "offset must be a non-negative integer and limit must be between 1 and 500." }); return; }
      const page = await getKnowledgeBackupPage(offset, limit);
      json(res, 200, page); return;
    } catch (error) { json(res, 503, { error: error instanceof Error ? error.message : "Knowledge backup failed." }); return; }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/backup/verify") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const input = await body(req) as any;
      if (input.format !== "veer-knowledge-backup" || ![1,2].includes(input.version) || !Array.isArray(input.items)) {
        json(res, 400, { error: "Unsupported backup format. Provide a VEER knowledge backup (version 1 or 2)." }); return;
      }
      const result = verifyKnowledgeBackupChecksum(input.items, input.checksum, input.manifest);
      json(res, 200, result); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Backup integrity verification failed." }); return; }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/restore/preview") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const input = await body(req) as any;
      if (input.format !== "veer-knowledge-backup" || ![1,2].includes(input.version) || !Array.isArray(input.items)) { json(res, 400, { error: "Unsupported backup format. Provide a VEER knowledge backup (version 1 or 2)." }); return; }
      const preview = previewKnowledgeBackupItems(input.items);
      json(res, 200, preview); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Restore preview failed." }); return; }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/restore") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const input = await body(req) as any;
      if (input.format !== "veer-knowledge-backup" || ![1,2].includes(input.version) || !Array.isArray(input.items)) { json(res, 400, { error: "Unsupported backup format. Provide a VEER knowledge backup (version 1 or 2)." }); return; }
      const integrity = verifyKnowledgeBackupChecksum(input.items, input.batch_checksum);
      if (!integrity.verified) { json(res, 400, { error: "Restore batch integrity verification failed." }); return; }
      const result = await restoreKnowledgeBackupItems(input.items);
      json(res, 200, result); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Knowledge restore failed." }); return; }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/restore/checkpoint") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const input = await body(req) as any;
      const checkpoint = await recordKnowledgeRestoreBatch(input);
      json(res, 201, { checkpoint }); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Could not save restore checkpoint." }); return; }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/restore/checkpoints") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const checksum = url.searchParams.get("checksum") || "";
      const checkpoints = await listKnowledgeRestoreBatches(checksum);
      json(res, 200, { checkpoints }); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Could not load restore checkpoints." }); return; }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/restore/progress") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const checksum = url.searchParams.get("checksum") || "";
      const itemBatchCount = Number(url.searchParams.get("item_batches"));
      const linkBatchCount = Number(url.searchParams.get("link_batches"));
      const checkpoints = await listKnowledgeRestoreBatches(checksum);
      const progress = summarizeKnowledgeRestoreProgress(checkpoints, itemBatchCount, linkBatchCount);
      json(res, 200, { checkpoints, progress }); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Could not summarize restore progress." }); return; }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/restore/audit") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const input = await body(req) as any;
      const audit = await recordKnowledgeRestoreAudit(input);
      json(res, 201, { audit }); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Could not save restore audit." }); return; }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/restore/audits") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const limit = Number(url.searchParams.get("limit") || 20);
      if (!Number.isInteger(limit) || limit < 1 || limit > 50) { json(res, 400, { error: "limit must be between 1 and 50." }); return; }
      const audits = await listKnowledgeRestoreAudits(limit);
      json(res, 200, { audits }); return;
    } catch (error) { json(res, 503, { error: error instanceof Error ? error.message : "Could not load restore audit history." }); return; }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/restore/links") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const input = await body(req) as any;
      if (input.format !== "veer-knowledge-backup" || ![1,2].includes(input.version) || !Array.isArray(input.links)) { json(res, 400, { error: "Provide a VEER backup version 1 or 2 and a links array." }); return; }
      const integrity = verifyKnowledgeBackupChecksum(input.links, input.batch_checksum);
      if (!integrity.verified) { json(res, 400, { error: "Duplicate-link batch integrity verification failed." }); return; }
      const result = await restoreKnowledgeDuplicateLinks(input.links);
      json(res, 200, result); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Duplicate relationship restore failed." }); return; }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/duplicates") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const duplicates = await getKnowledgeDuplicateCandidates();
      json(res, 200, { duplicates, policy: "High text similarity is a review suggestion only. No records are merged, deleted, or automatically approved; compare source URLs, dates, and context manually." }); return;
    } catch (error) {
      json(res, 503, { error: error instanceof Error ? error.message : "Knowledge duplicate scan failed." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/duplicates/linked") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try { const links = await listKnowledgeDuplicateLinks(); json(res, 200, { links }); return; }
    catch (error) { json(res, 503, { error: error instanceof Error ? error.message : "Could not list duplicate links." }); return; }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/duplicates/unlink") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const input = await body(req) as any;
      if (typeof input.duplicateId !== "string" || typeof input.canonicalId !== "string") { json(res, 400, { error: "Provide duplicateId and canonicalId." }); return; }
      const result = await unlinkKnowledgeDuplicate(input.duplicateId, input.canonicalId);
      json(res, 200, { ok: true, id: result.id, note: "Only the matching duplicate relationship was cleared. The record remains stored and can be retrieved again." }); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Could not unlink duplicate relationship." }); return; }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/duplicates/mark") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const input = await body(req) as any;
      if (typeof input.duplicateId !== "string" || typeof input.canonicalId !== "string") { json(res, 400, { error: "duplicateId and canonicalId are required." }); return; }
      const link = await markKnowledgeDuplicate(input.duplicateId, input.canonicalId);
      json(res, 200, { link, note: "The duplicate record is now excluded from chat knowledge retrieval. Both source records remain stored; no source record is deleted or merged." }); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Could not mark duplicate." }); return; }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/contradictions") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const contradictions = await getKnowledgeContradictions();
      json(res, 200, { contradictions, policy: "These are heuristic review flags based on same-title text with polarity or numeric differences. They are not proof of a factual contradiction; compare original sources and context." }); return;
    } catch (error) {
      json(res, 503, { error: error instanceof Error ? error.message : "Knowledge contradiction scan failed." }); return;
    }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/refresh") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const input = await body(req);
      if (typeof input.knowledgeId !== "string") { json(res, 400, { error: "Provide knowledgeId." }); return; }
      const result = await refreshKnowledgeItem(input.knowledgeId);
      if (!result) { json(res, 404, { error: "Knowledge item not found." }); return; }
      json(res, 200, { ...result, note: "New search snippets are saved as unverified. Refreshing does not overwrite or auto-approve the original item." }); return;
    } catch (error) {
      json(res, 502, { error: error instanceof Error ? error.message : "Knowledge refresh failed." }); return;
    }
  }

  if (req.method === "POST" && url.pathname === "/api/knowledge/refresh-due") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const dueItems = await claimDueKnowledgeItems(5);
      const results = [];
      for (const item of dueItems) {
        try {
          const refreshed = await refreshKnowledgeItem(String(item.id));
          results.push({ id: item.id, status: refreshed ? "refreshed" : "missing", discovered: refreshed?.discovered || 0 });
        } catch (error) {
          await recordKnowledgeRefreshFailure(String(item.id)).catch(() => null);
          results.push({ id: item.id, status: "retry_scheduled", error: error instanceof Error ? error.message : "Refresh failed." });
        }
      }
      json(res, 200, { processed: results.length, results, note: "New snippets remain unverified; rejected items are not refreshed automatically." }); return;
    } catch (error) {
      json(res, 503, { error: error instanceof Error ? error.message : "Due knowledge refresh failed." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/quality") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const report = await getKnowledgeQualityReport();
      json(res, 200, report); return;
    } catch (error) {
      json(res, 503, { error: error instanceof Error ? error.message : "Knowledge quality report failed." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/knowledge/review") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try { const items = await listKnowledgeForReview(); json(res, 200, { items }); return; }
    catch (error) { json(res, 503, { error: error instanceof Error ? error.message : "Knowledge review failed." }); return; }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/review") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required." }); return; }
    try {
      const input = await body(req);
      if (typeof input.knowledgeId !== "string" || (input.verificationStatus !== "verified" && input.verificationStatus !== "rejected")) {
        json(res, 400, { error: "Provide knowledgeId and verificationStatus (verified or rejected)." }); return;
      }
      const item = await updateKnowledgeVerification(input.knowledgeId, input.verificationStatus);
      if (!item) { json(res, 404, { error: "Unverified knowledge item not found." }); return; }
      json(res, 200, { item }); return;
    } catch (error) { json(res, 400, { error: error instanceof Error ? error.message : "Could not update knowledge status." }); return; }
  }
  if (req.method === "POST" && url.pathname === "/api/knowledge/learn") {
    if (!validKnowledgeToken(req.headers.authorization)) { json(res, 401, { error: "A valid VEER cloud bearer token is required to save knowledge." }); return; }
    try {
      const input = await body(req);
      if (!input.title || !input.content || !input.sourceUrl || !input.sourceName) {
        json(res, 400, { error: "title, content, sourceUrl, and sourceName are required." }); return;
      }
      const item = await saveKnowledgeItem({ title: input.title, content: input.content, sourceUrl: input.sourceUrl, sourceName: input.sourceName });
      json(res, 201, { item, note: "Saved as unverified source material. Verify it against reliable independent sources before treating it as fact." }); return;
    } catch (error) {
      json(res, 400, { error: error instanceof Error ? error.message : "Knowledge item could not be saved." }); return;
    }
  }
  if (req.method === "GET" && url.pathname === "/api/health") {
    const providers = await configuredProvidersWithVault();
    const active = selectedProvider(providers);
    const vault = await providerVaultHealth();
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
    const availableProviders = await configuredProvidersWithVault();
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
    // The current shared bearer token is an administrator credential, not a per-user identity.
    // Fail closed: public chat requests must never read the shared knowledge table.
    const sharedKnowledgeAccess = hasDatabase && validKnowledgeToken(req.headers.authorization);
    const savedKnowledgeTask = sharedKnowledgeAccess
      ? searchKnowledge((input.prompt || "").slice(0, 200)).catch(() => [])
      : Promise.resolve([]);
    const webSearchTask = wantsWeb
      ? searchWeb(input.prompt || "", AbortSignal.any([controller.signal, AbortSignal.timeout(12000)])).catch(() => [])
      : Promise.resolve([]);
    const [savedKnowledge, webResults] = await Promise.all([savedKnowledgeTask, webSearchTask]);
    // Auto-learning is doubly opt-in: the user must enable both composer toggles and the server owner must enable VEER_AUTO_LEARN.
    // Only source snippets are stored, at most three per request, and saveKnowledgeItem always marks them unverified.
    const learnableResults = autoLearnCandidates(webResults, sharedKnowledgeAccess && input.webSearch === true && input.autoLearn === true, process.env.VEER_AUTO_LEARN === "true");
    if (hasDatabase && learnableResults.length) {
      await Promise.allSettled(learnableResults.map(item => saveKnowledgeItem({
        title: item.title, content: item.snippet, sourceUrl: item.url, sourceName: item.source
      })));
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
