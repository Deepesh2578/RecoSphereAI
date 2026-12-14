import type { CatalogItemSummary } from './catalog';

export interface RecommendationSignals {
  positiveSimilarity: number | null;
  textSimilarity: number | null;
  negativeSimilarity: number | null;
  categoryMatch: boolean;
  sources: string[];
  negativePenaltyApplied: boolean;
  discovery: boolean;
  /** Normalized content score, or null when no content evidence exists. */
  contentScore: number | null;
  /** Normalized collaborative score after support confidence and penalties. */
  collaborativeScore: number | null;
  /** Number of distinct other users whose explicit feedback supports the item. */
  collaborativeSupport: number;
  collaborativeApplied: boolean;
}

export interface CollaborativeMetadata {
  applied: boolean;
  seedCount: number;
  candidateCount: number;
  minSupport: number;
  maxSupport: number;
  /** Null when collaborative evidence was applied; otherwise a stable reason code. */
  reason: string | null;
}

export interface RecommendationItem {
  item: CatalogItemSummary;
  rank: number;
  score: number | null;
  signals: RecommendationSignals;
  reasons: string[];
}

export interface RecommendationApplied {
  sourceItemId: string | null;
  categoryPreferences: string[];
  positiveItemIds: string[];
  negativeItemIds: string[];
  textPreference: string | null;
  category: string | null;
  diversity: boolean;
  negativeSuppressedCount: number;
}

export interface RecommendationResponse {
  strategy: 'similar' | 'preferences' | 'discovery' | string;
  personalized: boolean;
  fallback: boolean;
  notice: string | null;
  applied: RecommendationApplied;
  content: RecommendationItem[];
  limit: number;
  totalElements: number;
  diversityApplied: boolean;
  diversityMethod: 'mmr' | 'none' | string;
  collaborative: CollaborativeMetadata;
}

export interface RecommendationPreferences {
  positiveItemIds?: string[];
  negativeItemIds?: string[];
  categoryPreferences?: string[];
  textPreference?: string;
  category?: string;
  limit?: number;
  diversity?: boolean;
}

export interface RecommendationListOptions {
  category?: string;
  limit?: number;
  diversity?: boolean;
}

export class RecommendationApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = 'RecommendationApiError';
    this.status = status;
  }
}

function buildListQueryString(options: RecommendationListOptions): string {
  const params = new URLSearchParams();
  if (options.category) params.set('category', options.category);
  if (options.limit !== undefined) params.set('limit', String(options.limit));
  if (options.diversity !== undefined) {
    params.set('diversity', String(options.diversity));
  }
  const value = params.toString();
  return value ? `?${value}` : '';
}

async function readError(response: Response, fallback: string): Promise<string> {
  try {
    const body = (await response.json()) as { message?: unknown };
    if (typeof body.message === 'string' && body.message.length > 0) {
      return body.message;
    }
  } catch {
    // A non-JSON error body keeps the status-based fallback message.
  }
  return fallback;
}

async function requestJson<T>(
  path: string,
  init: RequestInit,
  label: string,
): Promise<T> {
  const response = await fetch(path, init);

  if (!response.ok) {
    throw new RecommendationApiError(
      response.status,
      await readError(response, `${label} failed with status ${response.status}`),
    );
  }

  return (await response.json()) as T;
}

/** Recommendations for one source item. Not personalized to a user. */
export function fetchSimilarItems(
  itemId: string,
  options: RecommendationListOptions = {},
  signal?: AbortSignal,
): Promise<RecommendationResponse> {
  return requestJson<RecommendationResponse>(
    `/api/v1/recommendations/similar/${encodeURIComponent(itemId)}${buildListQueryString(options)}`,
    { signal, headers: { Accept: 'application/json' } },
    'Similar-item request',
  );
}

/** Non-personalized catalog discovery, ordered by category and recency. */
export function fetchDiscovery(
  options: RecommendationListOptions = {},
  signal?: AbortSignal,
): Promise<RecommendationResponse> {
  return requestJson<RecommendationResponse>(
    `/api/v1/recommendations/discover${buildListQueryString(options)}`,
    { signal, headers: { Accept: 'application/json' } },
    'Discovery request',
  );
}

/** Explicit, request-scoped preferences. Nothing is persisted. */
export function fetchRecommendations(
  preferences: RecommendationPreferences,
  signal?: AbortSignal,
): Promise<RecommendationResponse> {
  return requestJson<RecommendationResponse>(
    '/api/v1/recommendations',
    {
      method: 'POST',
      signal,
      headers: {
        Accept: 'application/json',
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(preferences),
    },
    'Recommendation request',
  );
}

/** Client-side guard mirroring the documented API bounds. */
export function validatePreferences(
  preferences: RecommendationPreferences,
): string | null {
  const positives = preferences.positiveItemIds ?? [];
  const negatives = preferences.negativeItemIds ?? [];
  const categories = preferences.categoryPreferences ?? [];

  if (positives.length > 10) {
    return 'Select at most 10 positive items.';
  }
  if (negatives.length > 10) {
    return 'Select at most 10 negative items.';
  }
  if (categories.length > 6) {
    return 'Select at most 6 category preferences.';
  }
  if ((preferences.textPreference ?? '').length > 500) {
    return 'Keep the text preference to 500 characters or fewer.';
  }
  if (preferences.limit !== undefined && preferences.limit < 1) {
    return 'The result limit must be at least 1.';
  }
  if (preferences.limit !== undefined && preferences.limit > 50) {
    return 'The result limit must be at most 50.';
  }
  if (positives.some((id) => negatives.includes(id))) {
    return 'An item cannot be both a positive and a negative preference.';
  }
  return null;
}
