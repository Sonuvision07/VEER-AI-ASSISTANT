export type KnowledgeBackupChecksum = { algorithm: "SHA-256"; value: string };
export function isValidKnowledgeBackupChecksum(checksum: unknown): checksum is KnowledgeBackupChecksum;
export function matchesKnowledgeBackupChecksum(actual: string, checksum: unknown): boolean;
