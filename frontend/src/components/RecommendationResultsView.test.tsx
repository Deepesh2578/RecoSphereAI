import { describe, expect, it } from 'vitest';
import { renderToStaticMarkup } from 'react-dom/server';
import { RecommendationResultsView } from './RecommendationResultsView';
import type { RecommendationResponse } from '../lib/recommendations';

const response: RecommendationResponse = {
  strategy: 'preferences',
  personalized: true,
  fallback: false,
  notice: null,
  applied: {
    sourceItemId: null,
    categoryPreferences: ['games'],
    positiveItemIds: ['20000000-0000-4000-8000-000000000009'],
    negativeItemIds: [],
    textPreference: 'coastal',
    category: null,
    diversity: true,
    negativeSuppressedCount: 0,
  },
  content: [
    {
      item: {
        id: '20000000-0000-4000-8000-000000000010',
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
      score: 0.8125,
      signals: {
        positiveSimilarity: 0.8,
        textSimilarity: 0.75,
        negativeSimilarity: null,
        categoryMatch: true,
        sources: ['positive_item', 'text_preference', 'category_preference'],
        negativePenaltyApplied: false,
        discovery: false,
        contentScore: 0.8125,
        collaborativeScore: null,
        collaborativeSupport: 0,
        collaborativeApplied: false,
      },
      reasons: [
        'Similar to “Harbor Lights” (0.800).',
        'Matches your declared text preference (0.750).',
        'Matches preferred category “Games”.',
      ],
    },
  ],
  limit: 10,
  totalElements: 1,
  diversityApplied: true,
  diversityMethod: 'mmr',
  collaborative: {
    applied: false,
    seedCount: 2,
    candidateCount: 0,
    minSupport: 2,
    maxSupport: 0,
    reason: 'no_supported_neighbors',
  },
};

function render(
  overrides: Partial<Parameters<typeof RecommendationResultsView>[0]> = {},
) {
  return renderToStaticMarkup(
    <RecommendationResultsView
      idle={false}
      loading={false}
      error={null}
      response={response}
      {...overrides}
    />,
  );
}

describe('RecommendationResultsView', () => {
  it('shows an idle prompt before a request', () => {
    const html = render({ idle: true, response: null });
    expect(html).toContain('Discovery is non-personalized');
  });

  it('shows a loading state', () => {
    const html = render({ loading: true, response: null });
    expect(html).toContain('Building recommendations');
    expect(html).toContain('role="status"');
  });

  it('shows an accessible error state', () => {
    const html = render({ error: 'Recommendations are unavailable.' });
    expect(html).toContain('role="alert"');
    expect(html).toContain('Recommendations are unavailable.');
  });

  it('shows a threshold empty state without inventing results', () => {
    const html = render({
      response: { ...response, content: [], totalElements: 0 },
    });
    expect(html).toContain('No items passed the relevance threshold');
    expect(html).not.toContain('Lantern Harbor');
  });

  it('renders grounded reasons, signals, sources, and scores', () => {
    const html = render();

    expect(html).toContain('Rank #1');
    expect(html).toContain('score 0.813');
    expect(html).toContain('Lantern Harbor');
    expect(html).toContain('Similar to “Harbor Lights”');
    expect(html).toContain('Positive similarity 0.800');
    expect(html).toContain('Text similarity 0.750');
    expect(html).toContain('Category match');
    expect(html).toContain('Positive items');
    expect(html).toContain('Text preference');
    expect(html).toContain('Personalized to this request');
    expect(html).toContain('Diversity: mmr');
  });

  it('labels fallback discovery results clearly', () => {
    const html = render({
      response: {
        ...response,
        strategy: 'discovery',
        personalized: false,
        fallback: true,
        notice: 'Fell back to non-personalized discovery.',
        diversityApplied: false,
        diversityMethod: 'none',
        content: [
          {
            ...response.content[0],
            score: null,
            reasons: ['Catalog discovery · category “Games”.'],
            signals: {
              ...response.content[0].signals,
              positiveSimilarity: null,
              textSimilarity: null,
              categoryMatch: false,
              sources: [],
              discovery: true,
            },
          },
        ],
      },
    });

    expect(html).toContain('Fell back to non-personalized discovery.');
    expect(html).toContain('Non-personalized');
    expect(html).toContain('Catalog discovery');
    expect(html).toContain('unranked');
    expect(html).toContain('Diversity: off');
  });

  it('renders optional per-item explicit-feedback actions', () => {
    const html = render({
      renderItemActions: (item) => <span>React to {item.title}</span>,
    });
    expect(html).toContain('React to Lantern Harbor');
  });

  it('renders hybrid collaborative evidence without exposing users', () => {
    const html = render({
      response: {
        ...response,
        strategy: 'hybrid',
        collaborative: {
          applied: true,
          seedCount: 2,
          candidateCount: 4,
          minSupport: 2,
          maxSupport: 3,
          reason: null,
        },
        content: [
          {
            ...response.content[0],
            signals: {
              ...response.content[0].signals,
              contentScore: 0.7,
              collaborativeScore: 0.42,
              collaborativeSupport: 3,
              collaborativeApplied: true,
              sources: [...response.content[0].signals.sources, 'collaborative'],
            },
            reasons: ['Combined content and collaborative evidence.'],
          },
        ],
      },
    });

    expect(html).toContain('Hybrid content + collaborative');
    expect(html).toContain('Collaborative: applied');
    expect(html).toContain('Collaborative score 0.420');
    expect(html).toContain('Support from 3 other users');
    expect(html).toContain('at least 2 other users');
    expect(html).toContain('Collaborative feedback');
  });

  it('labels collaborative-only results with aggregate support', () => {
    const html = render({
      response: {
        ...response,
        strategy: 'collaborative',
        personalized: true,
        fallback: false,
        collaborative: {
          applied: true,
          seedCount: 2,
          candidateCount: 1,
          minSupport: 2,
          maxSupport: 2,
          reason: null,
        },
        content: [
          {
            ...response.content[0],
            score: 0.408,
            signals: {
              ...response.content[0].signals,
              positiveSimilarity: null,
              textSimilarity: null,
              categoryMatch: false,
              sources: ['collaborative'],
              contentScore: null,
              collaborativeScore: 0.408,
              collaborativeSupport: 2,
              collaborativeApplied: true,
            },
            reasons: [
              'Users with overlapping explicit feedback also preferred this item (2 other users, collaborative score 0.408).',
            ],
          },
        ],
      },
    });

    expect(html).toContain('Collaborative feedback');
    expect(html).toContain('Support from 2 other users');
    expect(html).toContain('2 other users');
  });

  it('shows why the collaborative stage was skipped', () => {
    const html = render({
      response: {
        ...response,
        strategy: 'preferences',
        collaborative: {
          applied: false,
          seedCount: 1,
          candidateCount: 0,
          minSupport: 2,
          maxSupport: 0,
          reason: 'insufficient_seeds',
        },
      },
    });

    expect(html).toContain('Collaborative: off (fewer than two positive seeds)');
  });

  it('never claims collaborative evidence when the stage was not applied', () => {
    const html = render({
      response: {
        ...response,
        collaborative: {
          applied: false,
          seedCount: 2,
          candidateCount: 0,
          minSupport: 2,
          maxSupport: 0,
          reason: 'no_supported_neighbors',
        },
        content: [
          {
            ...response.content[0],
            signals: {
              ...response.content[0].signals,
              // Inconsistent payloads must not surface collaborative claims.
              collaborativeScore: 0.42,
              collaborativeSupport: 3,
              collaborativeApplied: false,
              sources: response.content[0].signals.sources,
            },
          },
        ],
      },
    });

    expect(html).not.toContain('Collaborative: applied');
    expect(html).not.toContain('Support from');
    expect(html).not.toContain('Collaborative score');
    expect(html).toContain('Collaborative: off (no supported neighbors)');
  });

  it('renders a single peer-support label without user identities', () => {
    const html = render({
      response: {
        ...response,
        strategy: 'collaborative',
        collaborative: {
          applied: true,
          seedCount: 2,
          candidateCount: 1,
          minSupport: 2,
          maxSupport: 2,
          reason: null,
        },
        content: [
          {
            ...response.content[0],
            signals: {
              ...response.content[0].signals,
              positiveSimilarity: null,
              textSimilarity: null,
              categoryMatch: false,
              sources: ['collaborative'],
              contentScore: null,
              collaborativeScore: 0.4,
              collaborativeSupport: 2,
              collaborativeApplied: true,
            },
            reasons: [
              'Users with overlapping explicit feedback also preferred this item (2 other users, collaborative score 0.400).',
            ],
          },
        ],
      },
    });

    expect(html).toContain('Support from 2 other users');
    expect(html).toContain('at least 2 other users');
    expect(html).not.toMatch(/eval_[a-z_]+_user_\d+/);
    expect(html).not.toMatch(/[0-9a-f]{8}-[0-9a-f]{4}-/);
  });
});
