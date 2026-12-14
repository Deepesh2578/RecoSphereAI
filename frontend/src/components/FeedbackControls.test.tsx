import { describe, expect, it } from 'vitest';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { renderToStaticMarkup } from 'react-dom/server';
import { FeedbackControls } from './FeedbackControls';
import type { FeedbackEntry } from '../lib/profile';

const baseEntry: FeedbackEntry = {
  item: {
    id: 'item-1',
    title: 'Lantern Harbor',
    categoryId: 'cat-1',
    categorySlug: 'movies',
    categoryName: 'Movies',
    releaseYear: 2023,
    active: true,
    tags: [],
    createdAt: '2026-12-13T10:00:00Z',
    updatedAt: '2026-12-13T10:00:00Z',
  },
  sentiment: null,
  saved: false,
  createdAt: '2026-12-13T10:00:00Z',
  updatedAt: '2026-12-13T10:00:00Z',
};

function render(entry?: FeedbackEntry) {
  const client = new QueryClient();
  return renderToStaticMarkup(
    <QueryClientProvider client={client}>
      <FeedbackControls itemId="item-1" entry={entry} />
    </QueryClientProvider>,
  );
}

describe('FeedbackControls', () => {
  it('offers like, dislike, and save when there is no feedback', () => {
    const html = render();
    expect(html).toContain('Like');
    expect(html).toContain('Dislike');
    expect(html).toContain('Save');
    expect(html).not.toContain('Saved');
    expect(html).not.toContain('Clear');
    expect(html.match(/aria-pressed="true"/g)).toBeNull();
  });

  it('marks liked and saved state and offers a clear action', () => {
    const html = render({ ...baseEntry, sentiment: 'LIKE', saved: true });
    expect(html).toContain('Saved');
    expect(html).toContain('Clear');
    expect(html.match(/aria-pressed="true"/g)).toHaveLength(2);
    expect(html.match(/aria-pressed="false"/g)).toHaveLength(1);
  });

  it('marks disliked state without implying saved', () => {
    const html = render({ ...baseEntry, sentiment: 'DISLIKE', saved: false });
    expect(html.match(/aria-pressed="true"/g)).toHaveLength(1);
    expect(html).toContain('Dislike');
    expect(html).not.toContain('Saved');
  });
});
