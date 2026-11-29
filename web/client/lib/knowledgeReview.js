import { timingSafeEqual } from "node:crypto";

export const REVIEW_STATUSES = new Set(["unverified", "verified", "rejected"]);
export function authenticateKnowledgeReview(authorization, expected) {
  const match = /^Bearer ([\\x21-\\x7e]{32,4096})$/.exec(authorization || "");
  if (typeof expected !== "string" || expected.length < 32 || !match) return false;
  const supplied = Buffer.from(match[1], "utf8");
  const configured = Buffer.from(expected, "utf8");
  return supplied.length === configured.length && timingSafeEqual(supplied, configured);
}
export function parseKnowledgeId(value) {
  if (typeof value !== "string" || !/^[1-9]\\d{0,17}$/.test(value)) return null;
  return value;
}
export function parseKnowledgeStatus(value) {
  return typeof value === "string" && REVIEW_STATUSES.has(value) ? value : null;
}
export function parseKnowledgeLimit(value) {
  const n = Number(value ?? 50);
  return Number.isInteger(n) && n >= 1 && n <= 100 ? n : null;
}
