export type KnowledgeBackupLink = {
  duplicate_id: string;
  canonical_id: string;
};

/** Collect structurally valid, non-self duplicate relationships from backup records. */
export function collectKnowledgeBackupLinks(items: unknown): KnowledgeBackupLink[];
