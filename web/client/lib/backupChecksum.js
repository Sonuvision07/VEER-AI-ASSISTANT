export function isValidKnowledgeBackupChecksum(checksum) {
  if (!checksum || typeof checksum !== "object" || Array.isArray(checksum)) return false;
  return checksum.algorithm === "SHA-256"
    && typeof checksum.value === "string"
    && /^[a-f0-9]{64}$/i.test(checksum.value);
}
