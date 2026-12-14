import { describe, expect, it, vi } from 'vitest';
import {
  fetchDiscovery,
  fetchRecommendations,
  fetchSimilarItems,
  RecommendationApiError,
  validatePreferences,
  type RecommendationResponse,
} from './recommendations';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

const response: RecommendationResponse = {
  strategy: 'discovery',
  personalized: false,
  fallback: false,
  notice: 'Non-personalized catalog discovery.',
  applied: {
    sourceItemId: null,
    categoryPreferences: [],
    positiveItemIds: [],
    negativeItemIds: [],
    textPreference: null,
    category: null,
    diversity: false,
    negativeSuppressedCount: 0,
  },
  content: [],
  limit: 10,
  totalElements: 0,
  diversityApplied: false,
  diversityMethod: 'none',
  collaborative: {
    applied: false,
    seedCount: 0,
    candidateCount: 0,
    minSupport: 2,
    maxSupport: 0,
    reason: 'not_evaluated',
  },
};

describe('validatePreferences', () => {
  it('accepts a valid explicit preference request', () => {
    expect(
      validatePreferences({
        positiveItemIds: ['a'],
        negativeItemIds: ['b'],
        categoryPreferences: ['movies'],
        textPreference: 'coastal mystery',
        limit: 10,
      }),
    ).toBeNull();
  });

  it('rejects overlapping positive and negative items', () => {
    expect(validatePreferences({ positiveItemIds: ['a'], negativeItemIds: ['a'] })).toContain(
      'both a positive and a negative',
    );
  });

  it('rejects oversize lists and text', () => {
    const ten = Array.from({ length: 11 }, (_, index) => `id-${index}`);
    expect(validatePreferences({ positiveItemIds: ten })).toContain('at most 10');
    expect(validatePreferences({ negativeItemIds: ten })).toContain('at most 10');
    expect(
      validatePreferences({
        categoryPreferences: ['a', 'b', 'c', 'd', 'e', 'f', 'g'],
      }),
    ).toContain('at most 6');
    expect(validatePreferences({ textPreference: 'x'.repeat(501) })).toContain(
      '500 characters',
    );
  });

  it('rejects limits outside the documented bounds', () => {
    expect(validatePreferences({ limit: 0 })).toContain('at least 1');
    expect(validatePreferences({ limit: 51 })).toContain('at most 50');
  });
});

describe('recommendation API client', () => {
  it('builds a bounded similar-items request and returns the envelope', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(response));
    vi.stubGlobal('fetch', fetchMock);
    const controller = new AbortController();

    const result = await fetchSimilarItems(
      '20000000-0000-4000-8000-000000000009',
      { category: 'games', limit: 5, diversity: true },
      controller.signal,
    );

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/recommendations/similar/20000000-0000-4000-8000-000000000009?category=games&limit=5&diversity=true',
      expect.objectContaining({
        signal: controller.signal,
        headers: { Accept: 'application/json' },
      }),
    );
    expect(result.strategy).toBe('discovery');
  });

  it('omits unset discovery filters', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(response));
    vi.stubGlobal('fetch', fetchMock);

    await fetchDiscovery({ limit: 3 });

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/recommendations/discover?limit=3',
      expect.objectContaining({ headers: { Accept: 'application/json' } }),
    );
  });

  it('posts explicit preferences as JSON', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(response));
    vi.stubGlobal('fetch', fetchMock);

    await fetchRecommendations({
      positiveItemIds: ['a'],
      textPreference: 'ocean',
      limit: 5,
      diversity: true,
    });

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/recommendations',
      expect.objectContaining({
        method: 'POST',
        headers: {
          Accept: 'application/json',
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          positiveItemIds: ['a'],
          textPreference: 'ocean',
          limit: 5,
          diversity: true,
        }),
      }),
    );
  });

  it('surfaces the backend message and status', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        jsonResponse(
          { status: 503, message: 'Text preference embedding failed' },
          503,
        ),
      ),
    );

    await expect(fetchRecommendations({ textPreference: 'ocean' })).rejects.toMatchObject({
      name: 'RecommendationApiError',
      status: 503,
      message: 'Text preference embedding failed',
    });
  });

  it('falls back to a status message for non-JSON errors', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(new Response('nope', { status: 500 })),
    );

    await expect(fetchDiscovery()).rejects.toEqual(
      expect.objectContaining({
        name: 'RecommendationApiError',
        status: 500,
        message: 'Discovery request failed with status 500',
      }),
    );
    expect(new RecommendationApiError(400, 'bad').status).toBe(400);
  });
});
