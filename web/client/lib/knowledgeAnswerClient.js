export class KnowledgeAnswerClientError extends Error {
  constructor(message, status = 0) { super(message); this.status = status; }
}

/**
 * Call the authenticated knowledge answer endpoint.
 * The bearer token is supplied by the caller and is never persisted by this module.
 */
export async function requestKnowledgeAnswer(query, token, {
  fetchImpl = fetch,
  signal,
  endpoint = "/api/knowledge/answer",
} = {}) {
  if (typeof query !== "string" || !query.trim() || query.trim().length > 500) {
    throw new KnowledgeAnswerClientError("Question must contain 1 to 500 characters");
  }
  if (typeof token !== "string" || token.length < 32 || token.length > 4096) {
    throw new KnowledgeAnswerClientError("A valid cloud access token is required", 401);
  }
  const response = await fetchImpl(endpoint, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: "Bearer " + token,
    },
    cache: "no-store",
    signal,
    body: JSON.stringify({ query: query.trim() }),
  });
  const payload = await response.json().catch(() => null);
  if (!response.ok || !payload?.ok || typeof payload.answer !== "string") {
    throw new KnowledgeAnswerClientError(
      typeof payload?.error === "string" ? payload.error : "Knowledge answer request failed",
      response.status,
    );
  }
  return payload;
}
