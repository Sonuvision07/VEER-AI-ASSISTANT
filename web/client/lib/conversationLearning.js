import { createHash } from "node:crypto";

export function buildConversationKnowledgeCandidate(learn, prompt, answer, conversationId) {
  if (learn !== true || typeof prompt !== "string" || typeof answer !== "string") return null;
  const question = prompt.trim().slice(0, 4000);
  const response = answer.trim().slice(0, 7900);
  if (question.length < 2 || response.length < 12) return null;
  const content = ("Question: " + question + "\nAnswer: " + response).slice(0, 12000);
  if (content.length < 12) return null;
  const normalized = content.normalize("NFKC").toLocaleLowerCase("en").replace(/\s+/g, " ").trim();
  const fingerprint = createHash("sha256").update(normalized).digest("hex");
  return {
    title: question.slice(0, 240),
    content,
    fingerprint,
    sourceType: "conversation",
    sourceRef: typeof conversationId === "string" ? conversationId.trim().slice(0, 500) || null : null,
    tags: ["conversation", "needs-review"],
    status: "unverified",
  };
}

export async function persistConversationKnowledge(sql, ownerId, candidate) {
  if (!candidate) return null;
  const rows = await sql`
    INSERT INTO veer_knowledge
      (owner_id, fingerprint, title, content, source_type, source_ref, tags, status, updated_at)
    VALUES
      (${ownerId}, ${candidate.fingerprint}, ${candidate.title}, ${candidate.content},
       ${candidate.sourceType}, ${candidate.sourceRef}, ${candidate.tags}, 'unverified', NOW())
    ON CONFLICT (owner_id, fingerprint) DO UPDATE SET
      title = EXCLUDED.title,
      source_type = EXCLUDED.source_type,
      source_ref = COALESCE(EXCLUDED.source_ref, veer_knowledge.source_ref),
      tags = (SELECT ARRAY(SELECT DISTINCT unnest(veer_knowledge.tags || EXCLUDED.tags))),
      status = CASE WHEN veer_knowledge.status IN ('verified','rejected') THEN veer_knowledge.status ELSE 'unverified' END,
      updated_at = NOW()
    RETURNING id, title, status
  `;
  return rows[0] || null;
}
