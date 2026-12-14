import { describe, expect, it, vi } from 'vitest';
import {
  buildSearchQueryString,
  fetchSearch,
  isAbortError,
  SearchApiError,
  type SearchResponse,
} from './search';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

const response: SearchResponse = {
  query: 'lantern',
  mode: 'hybrid',
  degraded: false,
  notice: null,
  content: [],
  page: 0,
  size: 10,
  totalElements: 0,
  totalPages: 0,
};

describe('buildSearchQueryString', () => {
  it('writes only documented parameters in a stable order', () => {
    expect(
      buildSearchQueryString({
        q: 'lighthouse town',
        mode: 'hybrid',
        category: 'games',
        active: true,
        page: 2,
        size: 10,
      }),
    ).toBe(
      '?q=lighthouse+town&mode=hybrid&category=games&active=true&page=2&size=10',
    );
  });

  it('omits undefined filters', () => {
    expect(buildSearchQueryString({ q: 'ocean', mode: 'semantic' })).toBe(
      '?q=ocean&mode=semantic',
    );
  });
});

describe('fetchSearch', () => {
  it('passes the abort signal and returns the search envelope', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(response));
    vi.stubGlobal('fetch', fetchMock);
    const controller = new AbortController();

    const result = await fetchSearch(
      { q: 'lantern', mode: 'hybrid', page: 0, size: 10 },
      controller.signal,
    );

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/search?q=lantern&mode=hybrid&page=0&size=10',
      expect.objectContaining({
        signal: controller.signal,
        headers: { Accept: 'application/json' },
      }),
    );
    expect(result.mode).toBe('hybrid');
  });

  it('surfaces the backend error message and status', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        jsonResponse(
          { status: 503, message: 'Search is temporarily unavailable' },
          503,
        ),
      ),
    );

    await expect(fetchSearch({ q: 'lantern' })).rejects.toMatchObject({
      name: 'SearchApiError',
      status: 503,
      message: 'Search is temporarily unavailable',
    });
  });

  it('falls back to a status message for non-JSON errors', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(new Response('not json', { status: 500 })),
    );

    await expect(fetchSearch({ q: 'lantern' })).rejects.toEqual(
      expect.objectContaining({
        name: 'SearchApiError',
        status: 500,
        message: 'Search request failed with status 500',
      }),
    );
  });
});

describe('isAbortError', () => {
  it('recognizes aborted fetches without relying on a DOMException global', () => {
    expect(isAbortError({ name: 'AbortError' })).toBe(true);
    expect(isAbortError(new Error('network'))).toBe(false);
    expect(isAbortError(new SearchApiError(500, 'nope'))).toBe(false);
    expect(isAbortError(null)).toBe(false);
  });
});
