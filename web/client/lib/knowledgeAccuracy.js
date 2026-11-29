const DAY_MS = 24 * 60 * 60 * 1000;

function validDate(value) {
  if (!value) return null;
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? null : date;
}

function normalized(value) {
  return String(value || "").trim().toLowerCase().replace(/\s+/g, " ");
}

function sourceScore(source, now) {
  let score = 0.5;
  try {
    const url = new URL(source?.url);
    const host = url.hostname.toLowerCase();
    if (url.protocol === "https:") score += 0.05;
    if (host.endsWith(".gov") || host.endsWith(".gov.in") || host.endsWith(".gov.uk")) score = 0.9;
    else if (host.endsWith(".edu") || host.endsWith(".ac.in")) score = 0.78;
  } catch {
    return 0;
  }

  const publishedAt = validDate(source?.publishedAt);
  if (publishedAt) {
    const ageDays = Math.max(0, (now.getTime() - publishedAt.getTime()) / DAY_MS);
    if (ageDays <= 365) score += 0.05;
    else if (ageDays > 365 * 3) score -= 0.1;
  }
  return Math.max(0, Math.min(1, score));
}

/**
 * Estimates evidence hygiene, not whether a claim is objectively true.
 * Domain labels are weak signals and must never be treated as proof.
 */
export function assessKnowledgeRecord(record, { now = new Date() } = {}) {
  const current = now instanceof Date ? now : new Date(now);
  const sources = Array.isArray(record?.sources) ? record.sources : [];
  const scores = sources.map(source => sourceScore(source, current));
  const sourceScoreAverage = scores.length
    ? scores.reduce((total, score) => total + score, 0) / scores.length
    : 0;
  const reviewAfter = validDate(record?.review_after ?? record?.reviewAfter);
  const stale = Boolean(reviewAfter && reviewAfter.getTime() <= current.getTime());
  const confidence = typeof record?.confidence === "number" &&
    Number.isFinite(record.confidence)
    ? Math.max(0, Math.min(1, record.confidence))
    : 0.5;
  const combinedScore = Math.round((confidence * 0.6 + sourceScoreAverage * 0.4) * 100) / 100;
  const sourceQuality = sources.length === 0 || sourceScoreAverage < 0.5
    ? "low"
    : sourceScoreAverage >= 0.75 ? "high" : "medium";
  const warnings = [];
  if (!sources.length) warnings.push("no_cited_sources");
  if (stale) warnings.push("review_overdue");
  if (confidence < 0.65) warnings.push("low_confidence");
  if (sources.length > 0 && sourceQuality === "low") warnings.push("weak_source_signals");
  return {
    score: combinedScore,
    source_quality: sourceQuality,
    stale,
    needs_verification: warnings.length > 0,
    warnings,
  };
}

/**
 * Flags only exact normalized-topic disagreements; it does not choose a winner.
 */
export function detectKnowledgeConflicts(records = []) {
  const byTopic = new Map();
  for (const record of records) {
    const topic = normalized(record?.topic);
    const summary = normalized(record?.summary);
    if (!topic || !summary) continue;
    if (!byTopic.has(topic)) byTopic.set(topic, new Set());
    byTopic.get(topic).add(summary);
  }
  return [...byTopic.entries()]
    .filter(([, summaries]) => summaries.size > 1)
    .map(([topic, summaries]) => ({
      topic,
      conflicting_versions: summaries.size,
      requires_review: true,
    }));
}
