import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  clearPreferences,
  fetchFeedback,
  fetchPersonalizedRecommendations,
  fetchPreferences,
  removeFeedback,
  sendFeedback,
  updatePreferences,
} from './profile';
import type { RecommendationResponse } from './recommendations';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

const preferences = {
  categories: [{ slug: 'movies', name: 'Movies' }],
  textPreference: 'slow coastal mystery',
  positiveItemIds: ['item-1'],
  negativeItemIds: [],
  updatedAt: '2026-12-13T10:00:00Z',
};

const feedbackEntry = {
  item: {
    id: 'item-1',
    title: 'Lantern Harbor',
    categoryId: 'cat-1',
    categorySlug: 'movies',
    categoryName: 'Movies',
    releaseYear: 2023,
    active: true,
    tags: ['mystery'],
    createdAt: '2026-12-13T10:00:00Z',
    updatedAt: '2026-12-13T10:00:00Z',
  },
  sentiment: 'LIKE',
  saved: true,
  createdAt: '2026-12-13T10:00:00Z',
  updatedAt: '2026-12-13T10:00:00Z',
};

const recommendationResponse: RecommendationResponse = {
  strategy: 'discovery',
  personalized: false,
  fallback: true,
  notice: 'No stored preferences or feedback yet.',
  applied: {
    sourceItemId: null,
    categoryPreferences: [],
    positiveItemIds: [],
    negativeItemIds: [],
    textPreference: null,
    category: null,
    diversity: true,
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
    reason: 'no_positive_seeds',
  },
};

beforeEach(() => {
  vi.stubGlobal('document', { cookie: 'XSRF-TOKEN=test-token' });
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('preference client', () => {
  it('loads the authenticated profile', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(preferences));
    vi.stubGlobal('fetch', fetchMock);

    await expect(fetchPreferences()).resolves.toEqual(preferences);
    expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/users/me/preferences');
  });

  it('replaces preferences with PUT semantics', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(preferences));
    vi.stubGlobal('fetch', fetchMock);

    await updatePreferences({
      categoryPreferences: ['movies'],
      textPreference: 'slow coastal mystery',
    });

    const [path, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(path).toBe('/api/v1/users/me/preferences');
    expect(init.method).toBe('PUT');
    expect(init.body).toBe(
      '{"categoryPreferences":["movies"],"textPreference":"slow coastal mystery"}',
    );
  });

  it('clears preferences with DELETE', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);

    await clearPreferences();

    const [path, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(path).toBe('/api/v1/users/me/preferences');
    expect(init.method).toBe('DELETE');
  });
});

describe('feedback client', () => {
  it('lists explicit feedback', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse([feedbackEntry]));
    vi.stubGlobal('fetch', fetchMock);

    await expect(fetchFeedback()).resolves.toEqual([feedbackEntry]);
    expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/users/me/feedback');
  });

  it('sends an explicit feedback action', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(feedbackEntry));
    vi.stubGlobal('fetch', fetchMock);

    await sendFeedback('item-1', 'LIKE');

    const [path, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(path).toBe('/api/v1/users/me/feedback');
    expect(init.method).toBe('POST');
    expect(init.body).toBe('{"itemId":"item-1","action":"LIKE"}');
  });

  it('treats a 204 feedback removal as no content', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);

    await expect(sendFeedback('item-1', 'REMOVE_FEEDBACK')).resolves.toBeUndefined();
    await removeFeedback('item-1');

    expect(fetchMock.mock.calls[1][0]).toBe(
      '/api/v1/users/me/feedback/item-1',
    );
    expect((fetchMock.mock.calls[1][1] as RequestInit).method).toBe('DELETE');
  });
});

describe('personalized recommendation client', () => {
  it('requests stored-signal recommendations with bounded options', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValue(jsonResponse(recommendationResponse));
    vi.stubGlobal('fetch', fetchMock);

    await fetchPersonalizedRecommendations({
      category: 'movies',
      limit: 10,
      diversity: true,
    });

    expect(fetchMock.mock.calls[0][0]).toBe(
      '/api/v1/users/me/recommendations?category=movies&limit=10&diversity=true',
    );
  });

  it('omits empty optional parameters', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValue(jsonResponse(recommendationResponse));
    vi.stubGlobal('fetch', fetchMock);

    await fetchPersonalizedRecommendations();

    expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/users/me/recommendations');
  });
});
