export type KnowledgeBackupLink = {
  duplicate_id: string;
  canonical_id: string;
};

/** Collect structurally valid, non-self duplicate relationships from backup records. */
export function collectKnowledgeBackupLinks(items: unknown): KnowledgeBackupLink[];

export type KnowledgeBackupLinkIssueCounts = { valid: number; invalid: number; missingTarget: number };

/** Count valid, malformed/self, and missing-target duplicate links in a backup. */
export function countKnowledgeBackupLinkIssues(items: unknown): KnowledgeBackupLinkIssueCounts;
