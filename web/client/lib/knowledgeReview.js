import { timingSafeEqual } from "node:crypto";

export const REVIEW_STATUSES = new Set(["unverified", "verified", "rejected"]);
export function authenticateKnowledgeReview(authorization, expected) {
  const match = /^Bearer ([\x21-\x7e]{32,4096})$/.exec(authorization || "");
  if (typeof expected !== "string" || expected.length < 32 || !match) return false;
  const supplied = Buffer.from(match[1], "utf8");
  const configured = Buffer.from(expected, "utf8");
  return supplied.length === configured.length && timingSafeEqual(supplied, configured);
}
export function parseKnowledgeId(value) {
  if (typeof value !== "string" || !/^[1-9]\d{0,17}$/.test(value)) return null;
  return value;
}
export function parseKnowledgeStatus(value) {
  return typeof value === "string" && REVIEW_STATUSES.has(value) ? value : null;
}
export function parseKnowledgeLimit(value) {
  const n = Number(value ?? 50);
  return Number.isInteger(n) && n >= 1 && n <= 100 ? n : null;
}

/**
 * Resolve the persisted status for a PATCH request.
 * Content edits must always return to human review and cannot be combined
 * with an explicit status transition in the same request.
 */
export function resolveKnowledgeEditStatus({ isEdit, hasStatus, requestedStatus }) {
  if (isEdit && hasStatus) return { ok: false, error: "Edit content and change review status in separate requests." };
  if (isEdit) return { ok: true, status: "unverified" };
  if (!hasStatus || !REVIEW_STATUSES.has(requestedStatus)) return { ok: false, error: "A valid review status is required." };
  return { ok: true, status: requestedStatus };
}
