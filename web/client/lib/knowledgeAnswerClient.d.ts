export interface KnowledgeCitation {
  title?: string;
  url: string;
  snippet?: string;
}

export interface KnowledgeAnswerPayload {
  ok: true;
  answer: string;
  citations?: KnowledgeCitation[];
  provider?: string;
  fallback_used?: boolean;
  saved_knowledge_used?: boolean;
  saved_knowledge_count?: number;
  web_search_used?: boolean;
  web_search_provider?: string | null;
}

export class KnowledgeAnswerClientError extends Error {
  status: number;
  constructor(message: string, status?: number);
}

export function requestKnowledgeAnswer(
  query: string,
  token: string,
  options?: {
    fetchImpl?: typeof fetch;
    signal?: AbortSignal;
    endpoint?: string;
  }
): Promise<KnowledgeAnswerPayload>;
