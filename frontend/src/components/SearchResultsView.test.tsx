import { describe, expect, it } from 'vitest';
import { renderToStaticMarkup } from 'react-dom/server';
import { SearchResultsView } from './SearchResultsView';
import type { SearchResponse } from '../lib/search';

const response: SearchResponse = {
  query: 'lantern',
  mode: 'hybrid',
  degraded: false,
  notice: null,
  content: [
    {
      item: {
        id: '20000000-0000-4000-8000-000000000009',
        title: 'Lantern Harbor',
        categoryId: '10000000-0000-4000-8000-000000000005',
        categorySlug: 'games',
        categoryName: 'Games',
        releaseYear: 2023,
        active: true,
        tags: ['cooperative', 'puzzle'],
        createdAt: '2026-12-13T00:00:00Z',
        updatedAt: '2026-12-13T00:00:00Z',
      },
      rank: 1,
      mode: 'hybrid',
      signals: {
        semantic: true,
        lexical: true,
        semanticRank: 1,
        lexicalRank: 1,
        semanticSimilarity: 0.812,
        lexicalScore: 0.42,
      },
      explanation: 'Matched by both semantic similarity and lexical terms.',
    },
  ],
  page: 1,
  size: 10,
  totalElements: 12,
  totalPages: 2,
};

function render(overrides: Partial<Parameters<typeof SearchResultsView>[0]> = {}) {
  return renderToStaticMarkup(
    <SearchResultsView
      idle={false}
      loading={false}
      error={null}
      response={response}
      onPageChange={() => undefined}
      {...overrides}
    />,
  );
}

describe('SearchResultsView', () => {
  it('shows an idle prompt before a query is entered', () => {
    const html = render({ idle: true, response: null });
    expect(html).toContain('Type a query to search the catalog');
  });

  it('shows a loading state', () => {
    const html = render({ loading: true, response: null });
    expect(html).toContain('Searching');
    expect(html).toContain('role="status"');
  });

  it('shows an accessible error state', () => {
    const html = render({ error: 'Search is temporarily unavailable.' });
    expect(html).toContain('role="alert"');
    expect(html).toContain('Search is temporarily unavailable.');
  });

  it('shows an empty state without inventing results', () => {
    const html = render({
      response: { ...response, content: [], totalElements: 0, totalPages: 0 },
    });
    expect(html).toContain('No active catalog items match');
    expect(html).not.toContain('Lantern Harbor');
  });

  it('renders ranked cards, grounded explanations, and signals', () => {
    const html = render();

    expect(html).toContain('Rank #1');
    expect(html).toContain('Lantern Harbor');
    expect(html).toContain('Games');
    expect(html).toContain('Matched by both semantic similarity and lexical terms.');
    expect(html).toContain('Semantic rank 1');
    expect(html).toContain('Lexical rank 1');
    expect(html).toContain('Similarity 0.812');
    expect(html).toContain('Page 2 of 2');
    expect(html).toContain('12 candidates');
  });

  it('shows the degraded-mode notice', () => {
    const html = render({
      response: {
        ...response,
        degraded: true,
        notice: 'Semantic ranking is temporarily unavailable; showing lexical results only.',
      },
    });
    expect(html).toContain('Semantic ranking is temporarily unavailable');
  });
});
