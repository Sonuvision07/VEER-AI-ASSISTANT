import { createHash, timingSafeEqual } from "node:crypto";
import { neon } from "@neondatabase/serverless";

export type KnowledgeStatus = "unverified" | "verified" | "rejected";
export type KnowledgeInput = {
  title: string;
  content: string;
  sourceType?: string;
  sourceRef?: string;
  tags?: string[];
  status?: KnowledgeStatus;
};

export function normalizeKnowledgeContent(value: string): string {
  return value.normalize("NFKC").toLocaleLowerCase("en").replace(/\s+/g, " ").trim();
}

export function knowledgeFingerprint(value: string): string {
  return createHash("sha256").update(normalizeKnowledgeContent(value)).digest("hex");
}

function database() {
  const url = process.env.DATABASE_URL || process.env.POSTGRES_URL;
  if (!url) throw new Error("Knowledge storage requires DATABASE_URL or POSTGRES_URL.");
  return neon(url);
}

function ownerId() {
  return process.env.VEER_CLOUD_OWNER_ID || "primary";
}

export async function saveKnowledge(input: KnowledgeInput) {
  const title = input.title.trim().slice(0, 240);
  const content = input.content.trim().slice(0, 12000);
  if (!title || content.length < 12) throw new Error("A title and at least 12 characters of knowledge content are required.");
  const status: KnowledgeStatus = input.status || "unverified";
  if (!["unverified", "verified", "rejected"].includes(status)) throw new Error("Invalid knowledge status.");
  const sourceType = (input.sourceType || "user").trim().slice(0, 40);
  const sourceRef = input.sourceRef?.trim().slice(0, 500) || null;
  const tags = [...new Set((input.tags || []).map(tag => tag.trim().toLowerCase().slice(0, 40)).filter(Boolean))].slice(0, 20);
  const fingerprint = knowledgeFingerprint(content);
  const sql = database();
  const rows = await sql`
    INSERT INTO veer_knowledge (owner_id, fingerprint, title, content, source_type, source_ref, tags, status, updated_at)
    VALUES (${ownerId()}, ${fingerprint}, ${title}, ${content}, ${sourceType}, ${sourceRef}, ${tags}, ${status}, now())
    ON CONFLICT (owner_id, fingerprint) DO UPDATE SET
      title = EXCLUDED.title,
      source_type = EXCLUDED.source_type,
      source_ref = COALESCE(EXCLUDED.source_ref, veer_knowledge.source_ref),
      tags = (SELECT ARRAY(SELECT DISTINCT unnest(veer_knowledge.tags || EXCLUDED.tags))),
      status = CASE WHEN veer_knowledge.status = 'verified' AND EXCLUDED.status = 'unverified'
        THEN 'verified' ELSE EXCLUDED.status END,
      updated_at = now()
    RETURNING id, title, content, source_type AS "sourceType", source_ref AS "sourceRef",
      tags, status, created_at AS "createdAt", updated_at AS "updatedAt"
  `;
  return rows[0];
}

export async function searchKnowledge(query: string, options: { includeUnverified?: boolean; limit?: number } = {}) {
  const term = query.trim().slice(0, 300);
  if (term.length < 2) throw new Error("Search query must contain at least 2 characters.");
  const limit = Math.min(20, Math.max(1, Math.floor(options.limit || 8)));
  const includeUnverified = options.includeUnverified === true;
  const sql = database();
  return sql`
    SELECT id, title, content, source_type AS "sourceType", source_ref AS "sourceRef",
      tags, status, created_at AS "createdAt", updated_at AS "updatedAt"
    FROM veer_knowledge
    WHERE owner_id = ${ownerId()}
      AND (status = 'verified' OR (${includeUnverified} AND status = 'unverified'))
      AND (to_tsvector('simple', title || ' ' || content || ' ' || array_to_string(tags, ' '))
           @@ plainto_tsquery('simple', ${term})
        OR title ILIKE ${'%' + term + '%'}
        OR content ILIKE ${'%' + term + '%'})
    ORDER BY CASE status WHEN 'verified' THEN 0 WHEN 'unverified' THEN 1 ELSE 2 END,
      updated_at DESC
    LIMIT ${limit}
  `;
}

/** Knowledge routes are private: the token stays server-side and is never returned by an endpoint. */
export function authorizeKnowledgeRequest(authorization: string | undefined): boolean {
  const expected = process.env.VEER_KNOWLEDGE_API_TOKEN || "";
  const supplied = authorization?.startsWith("Bearer ") ? authorization.slice(7) : "";
  if (expected.length < 32 || supplied.length !== expected.length) return false;
  return timingSafeEqual(Buffer.from(supplied), Buffer.from(expected));
}

/** Build a private, explicitly opted-in conversation memory candidate. Never mark model output verified. */
export function buildConversationKnowledgeCandidate(
  learn: boolean,
  prompt: string,
  answer: string,
  conversationId?: string
): KnowledgeInput | null {
  if (learn !== true) return null;
  const question = prompt.trim().slice(0, 4000);
  const response = answer.trim().slice(0, 8000);
  if (question.length < 2 || response.length < 12) return null;
  return {
    title: question.slice(0, 240),
    content: "Question: " + question + "\nAnswer: " + response,
    sourceType: "conversation",
    sourceRef: conversationId?.trim().slice(0, 500) || undefined,
    tags: ["conversation", "needs-review"],
    status: "unverified"
  };
}
