export function isValidKnowledgeBackupChecksum(checksum) {
  if (!checksum || typeof checksum !== "object" || Array.isArray(checksum)) return false;
  return checksum.algorithm === "SHA-256"
    && typeof checksum.value === "string"
    && /^[a-f0-9]{64}$/i.test(checksum.value);
}

export function matchesKnowledgeBackupChecksum(actual, checksum) {
  return typeof actual === "string"
    && /^[a-f0-9]{64}$/i.test(actual)
    && isValidKnowledgeBackupChecksum(checksum)
    && actual.toLowerCase() === checksum.value.toLowerCase();
}
