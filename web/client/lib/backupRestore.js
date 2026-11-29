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
