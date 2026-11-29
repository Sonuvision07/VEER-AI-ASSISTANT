const KNOWLEDGE_ID_PATTERN = /^[a-f0-9]{32,64}$/i;

export function collectKnowledgeBackupLinks(items) {
  if (!Array.isArray(items)) return [];
  return items.flatMap(item => {
    if (!item || typeof item !== "object" || Array.isArray(item)) return [];
    const duplicateId = item.id;
    const canonicalId = item.duplicate_of;
    if (typeof duplicateId !== "string" || !KNOWLEDGE_ID_PATTERN.test(duplicateId)) return [];
    if (typeof canonicalId !== "string" || !KNOWLEDGE_ID_PATTERN.test(canonicalId)) return [];
    if (duplicateId.toLowerCase() === canonicalId.toLowerCase()) return [];
    return [{ duplicate_id: duplicateId, canonical_id: canonicalId }];
  });
}

export function countKnowledgeBackupLinkIssues(items) {
  if (!Array.isArray(items)) return { valid: 0, invalid: 0, missingTarget: 0 };
  const ids = new Set(items.filter(item => item && typeof item === "object" && !Array.isArray(item)
    && typeof item.id === "string" && KNOWLEDGE_ID_PATTERN.test(item.id)).map(item => item.id.toLowerCase()));
  let valid = 0, invalid = 0, missingTarget = 0;
  for (const item of items) {
    if (!item || typeof item !== "object" || Array.isArray(item) || item.duplicate_of == null) continue;
    if (typeof item.id !== "string" || !KNOWLEDGE_ID_PATTERN.test(item.id)
      || typeof item.duplicate_of !== "string" || !KNOWLEDGE_ID_PATTERN.test(item.duplicate_of)
      || item.id.toLowerCase() === item.duplicate_of.toLowerCase()) { invalid++; continue; }
    if (!ids.has(item.duplicate_of.toLowerCase())) { missingTarget++; continue; }
    valid++;
  }
  return { valid, invalid, missingTarget };
}
