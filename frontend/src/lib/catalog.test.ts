import { describe, expect, it, vi } from 'vitest';
import { fetchCatalog, fetchCategories } from './catalog';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('fetchCatalog', () => {
  it('builds allow-listed query parameters and returns the page', async () => {
    const fetchMock = vi.fn().mockResolvedValue(
      jsonResponse({
        content: [],
        page: 1,
        size: 5,
        totalElements: 6,
        totalPages: 2,
      }),
    );
    vi.stubGlobal('fetch', fetchMock);

    const page = await fetchCatalog({
      page: 1,
      size: 5,
      sort: 'title,asc',
      category: 'movies',
      active: true,
    });

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/catalog?page=1&size=5&sort=title%2Casc&category=movies&active=true',
      expect.objectContaining({ headers: { Accept: 'application/json' } }),
    );
    expect(page.totalElements).toBe(6);
    expect(page.totalPages).toBe(2);
  });

  it('omits empty filters and surfaces HTTP failures', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse({}, 500));
    vi.stubGlobal('fetch', fetchMock);

    await expect(
      fetchCatalog({ category: undefined, q: '' }),
    ).rejects.toThrow('Request failed with status 500');
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/catalog',
      expect.anything(),
    );
  });
});

describe('fetchCategories', () => {
  it('loads category reference data', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        jsonResponse([
          { id: '1', slug: 'movies', name: 'Movies', description: null },
        ]),
      ),
    );

    await expect(fetchCategories()).resolves.toEqual([
      { id: '1', slug: 'movies', name: 'Movies', description: null },
    ]);
  });
});
