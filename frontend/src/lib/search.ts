import type { CatalogItemSummary } from './catalog';

export type SearchMode = 'hybrid' | 'semantic' | 'lexical';

export interface SearchSignals {
  semantic: boolean;
  lexical: boolean;
  semanticRank: number | null;
  lexicalRank: number | null;
  semanticSimilarity: number | null;
  lexicalScore: number | null;
}

export interface SearchResultItem {
  item: CatalogItemSummary;
  rank: number;
  mode: SearchMode;
  signals: SearchSignals;
  explanation: string;
}

export interface SearchResponse {
  query: string;
  mode: SearchMode;
  degraded: boolean;
  notice: string | null;
  content: SearchResultItem[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface SearchQuery {
  q: string;
  mode?: SearchMode;
  category?: string;
  active?: boolean;
  page?: number;
  size?: number;
}

export class SearchApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = 'SearchApiError';
    this.status = status;
  }
}

/** Build only the parameters the backend documents and accepts. */
export function buildSearchQueryString(query: SearchQuery): string {
  const params = new URLSearchParams();
  params.set('q', query.q);

  if (query.mode) params.set('mode', query.mode);
  if (query.category) params.set('category', query.category);
  if (query.active !== undefined) params.set('active', String(query.active));
  if (query.page !== undefined) params.set('page', String(query.page));
  if (query.size !== undefined) params.set('size', String(query.size));

  return `?${params.toString()}`;
}

export function isAbortError(error: unknown): boolean {
  return (
    typeof error === 'object' &&
    error !== null &&
    'name' in error &&
    (error as { name?: unknown }).name === 'AbortError'
  );
}

export async function fetchSearch(
  query: SearchQuery,
  signal?: AbortSignal,
): Promise<SearchResponse> {
  const response = await fetch(`/api/v1/search${buildSearchQueryString(query)}`, {
    signal,
    headers: { Accept: 'application/json' },
  });

  if (!response.ok) {
    let message = `Search request failed with status ${response.status}`;
    try {
      const body = (await response.json()) as { message?: unknown };
      if (typeof body.message === 'string' && body.message.length > 0) {
        message = body.message;
      }
    } catch {
      // A non-JSON error body keeps the status-based fallback message.
    }
    throw new SearchApiError(response.status, message);
  }

  return (await response.json()) as SearchResponse;
}
