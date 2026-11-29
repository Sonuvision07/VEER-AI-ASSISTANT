export type KnowledgeBackupLink = {
  duplicate_id: string;
  canonical_id: string;
};

/** Collect structurally valid, non-self duplicate relationships from backup records. */
export function collectKnowledgeBackupLinks(items: unknown): KnowledgeBackupLink[];

/** Count valid, malformed/self, and missing-target duplicate links in a backup. */
export function countKnowledgeBackupLinkIssues(items: unknown): { valid: number; invalid: number; missingTarget: number };
