export async function searchVerifiedKnowledge(sql, ownerId, query, limit = 5) {
  const term = typeof query === "string" ? query.trim().slice(0, 300) : "";
  if (term.length < 2) return [];
  const safeLimit = Number.isInteger(limit) ? Math.min(8, Math.max(1, limit)) : 5;
  return sql`
    SELECT id::text AS id, title, content, source_type AS "sourceType",
      source_ref AS "sourceRef", tags, updated_at AS "updatedAt"
    FROM veer_knowledge
    WHERE owner_id = ${ownerId}
      AND status = 'verified'
      AND (
        to_tsvector('simple', title || ' ' || content || ' ' || array_to_string(tags, ' '))
          @@ plainto_tsquery('simple', ${term})
        OR title ILIKE ${'%' + term + '%'}
        OR content ILIKE ${'%' + term + '%'}
      )
    ORDER BY updated_at DESC
    LIMIT ${safeLimit}
  `;
}

export function buildVerifiedKnowledgeContext(items, maxChars = 7000) {
  if (!Array.isArray(items) || !items.length) return "";
  const limit = Math.min(10000, Math.max(500, Number.isFinite(maxChars) ? maxChars : 7000));
  const sections = [];
  let used = 0;
  for (const item of items) {
    if (!item || item.status && item.status !== "verified") continue;
    const title = String(item.title || "Untitled").slice(0, 240);
    const content = String(item.content || "").slice(0, 1800);
    if (!content.trim()) continue;
    const source = String(item.sourceRef || item.sourceType || "VEER knowledge").slice(0, 300);
    const sourceId = String(item.id || "").replace(/[^0-9]/g, "").slice(0, 20);\n    const citation = sourceId ? "Citation token: [[VEER_SOURCE:" + sourceId + "]]\\n" : "";\n    const section = "[Verified knowledge: " + title + "]\\n" + citation + "Source reference: " + source + "\\n" + content;
    if (used + section.length > limit) {
      const remaining = limit - used;
      if (remaining > 200) sections.push(section.slice(0, remaining));
      break;
    }
    sections.push(section);
    used += section.length;
  }
  return sections.length ? sections.join("\n\n") : "";
}
