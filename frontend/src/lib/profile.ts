import type { CatalogItemSummary } from './catalog';
import { requestJson } from './api';
import type { RecommendationResponse } from './recommendations';

export interface CategoryPreference {
  slug: string;
  name: string;
}

export interface UserPreferences {
  categories: CategoryPreference[];
  textPreference: string | null;
  positiveItemIds: string[];
  negativeItemIds: string[];
  updatedAt: string | null;
}

export interface PreferenceUpdate {
  categoryPreferences: string[];
  textPreference: string | null;
}

export type FeedbackSentiment = 'LIKE' | 'DISLIKE' | null;
export type FeedbackAction = 'LIKE' | 'DISLIKE' | 'SAVE' | 'REMOVE_FEEDBACK';

export interface FeedbackEntry {
  item: CatalogItemSummary;
  sentiment: FeedbackSentiment;
  saved: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface PersonalizedOptions {
  category?: string;
  limit?: number;
  diversity?: boolean;
}

export const MAX_CATEGORY_PREFERENCES = 6;
export const MAX_TEXT_PREFERENCE_LENGTH = 500;

export function fetchPreferences(signal?: AbortSignal): Promise<UserPreferences> {
  return requestJson<UserPreferences>('/api/v1/users/me/preferences', { signal });
}

/**
 * PUT semantics: the supplied categories and text replace the stored profile.
 * An empty list clears categories; blank text clears the text preference.
 */
export function updatePreferences(
  update: PreferenceUpdate,
): Promise<UserPreferences> {
  return requestJson<UserPreferences>('/api/v1/users/me/preferences', {
    method: 'PUT',
    body: {
      categoryPreferences: update.categoryPreferences,
      textPreference: update.textPreference,
    },
  });
}

export async function clearPreferences(): Promise<void> {
  await requestJson<void>('/api/v1/users/me/preferences', { method: 'DELETE' });
}

export function fetchFeedback(signal?: AbortSignal): Promise<FeedbackEntry[]> {
  return requestJson<FeedbackEntry[]>('/api/v1/users/me/feedback', { signal });
}

/**
 * Applies one explicit action. LIKE/DISLIKE are mutually exclusive, SAVE is an
 * independent flag, and REMOVE_FEEDBACK deletes the row (204).
 */
export function sendFeedback(
  itemId: string,
  action: FeedbackAction,
): Promise<FeedbackEntry | undefined> {
  return requestJson<FeedbackEntry | undefined>('/api/v1/users/me/feedback', {
    method: 'POST',
    body: { itemId, action },
  });
}

export async function removeFeedback(itemId: string): Promise<void> {
  await requestJson<void>(
    `/api/v1/users/me/feedback/${encodeURIComponent(itemId)}`,
    { method: 'DELETE' },
  );
}

function buildPersonalizedQuery(options: PersonalizedOptions): string {
  const params = new URLSearchParams();
  if (options.category) params.set('category', options.category);
  if (options.limit !== undefined) params.set('limit', String(options.limit));
  if (options.diversity !== undefined) {
    params.set('diversity', String(options.diversity));
  }
  const value = params.toString();
  return value ? `?${value}` : '';
}

/**
 * Recommendations derived only from the authenticated user's stored category,
 * text, and explicit item feedback. No click/view history is used.
 */
export function fetchPersonalizedRecommendations(
  options: PersonalizedOptions = {},
  signal?: AbortSignal,
): Promise<RecommendationResponse> {
  return requestJson<RecommendationResponse>(
    `/api/v1/users/me/recommendations${buildPersonalizedQuery(options)}`,
    { signal },
  );
}
