import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { useAuth } from '../auth/useAuth';
import { FeedbackControls } from '../components/FeedbackControls';
import { RecommendationResultsView } from '../components/RecommendationResultsView';
import { ApiError, describeApiError } from '../lib/api';
import { fetchCategories, type CatalogItemSummary } from '../lib/catalog';
import {
  fetchFeedback,
  fetchPersonalizedRecommendations,
} from '../lib/profile';

const DEFAULT_LIMIT = 10;

export function PersonalizedPage() {
  const { user } = useAuth();
  const [category, setCategory] = useState('');
  const [limit, setLimit] = useState(DEFAULT_LIMIT);
  const [diversity, setDiversity] = useState(true);

  const categories = useQuery({
    queryKey: ['catalog', 'categories'],
    queryFn: ({ signal }) => fetchCategories(signal),
  });

  const feedback = useQuery({
    queryKey: ['feedback'],
    queryFn: ({ signal }) => fetchFeedback(signal),
  });

  const feedbackByItem = useMemo(
    () =>
      new Map((feedback.data ?? []).map((entry) => [entry.item.id, entry])),
    [feedback.data],
  );

  const recommendations = useQuery({
    queryKey: ['personalized', category, limit, diversity],
    retry: false,
    queryFn: ({ signal }) =>
      fetchPersonalizedRecommendations(
        {
          category: category || undefined,
          limit,
          diversity,
        },
        signal,
      ),
  });

  const sessionExpired =
    recommendations.isError &&
    recommendations.error instanceof ApiError &&
    recommendations.error.status === 401;

  function renderActions(item: CatalogItemSummary) {
    return (
      <FeedbackControls itemId={item.id} entry={feedbackByItem.get(item.id)} />
    );
  }

  return (
    <div className="space-y-8">
      <header className="space-y-3">
        <p className="text-sm font-semibold uppercase tracking-[0.2em] text-cyan-400">
          Phase 8 · For you
        </p>
        <h1 className="text-3xl font-bold tracking-tight text-slate-50">
          Personalized recommendations for {user?.username}
        </h1>
        <p className="max-w-2xl text-sm leading-relaxed text-slate-400">
          This list combines the existing content signals with a transparent
          item-item collaborative baseline over explicit feedback. Collaborative
          evidence only appears when at least two other users share positive
          feedback, and only aggregate counts are shown. There is no implicit
          behavioral tracking.
        </p>
      </header>

      <section className="space-y-4 rounded-2xl border border-slate-800 bg-slate-900/40 p-5">
        <div className="grid gap-3 sm:grid-cols-3">
          <div className="space-y-1">
            <label
              htmlFor="personalized-category"
              className="text-sm font-medium text-slate-300"
            >
              Limit to category (optional)
            </label>
            <select
              id="personalized-category"
              value={category}
              onChange={(event) => setCategory(event.target.value)}
              className="w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-200 focus:border-cyan-400 focus:outline-none"
            >
              <option value="">All categories</option>
              {categories.data?.map((entry) => (
                <option key={entry.id} value={entry.slug}>
                  {entry.name}
                </option>
              ))}
            </select>
          </div>

          <div className="space-y-1">
            <label
              htmlFor="personalized-limit"
              className="text-sm font-medium text-slate-300"
            >
              Results
            </label>
            <input
              id="personalized-limit"
              type="number"
              min={1}
              max={20}
              value={limit}
              onChange={(event) => {
                const next = Number(event.target.value);
                setLimit(Number.isFinite(next) ? Math.min(20, Math.max(1, next)) : 1);
              }}
              className="w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-200 focus:border-cyan-400 focus:outline-none"
            />
          </div>

          <label className="flex items-end gap-2 pb-2 text-sm text-slate-300">
            <input
              type="checkbox"
              checked={diversity}
              onChange={(event) => setDiversity(event.target.checked)}
            />
            Diversify results (MMR)
          </label>
        </div>

        <div className="flex flex-wrap items-center gap-3">
          <Link
            to="/profile"
            className="rounded-lg border border-slate-700 px-3 py-2 text-sm font-medium text-slate-200 transition-colors hover:border-slate-500"
          >
            Edit your preferences
          </Link>
          {recommendations.data ? (
            <span className="text-xs text-slate-500">
              {recommendations.data.applied.positiveItemIds.length} positive ·{' '}
              {recommendations.data.applied.negativeItemIds.length} negative ·{' '}
              {recommendations.data.applied.categoryPreferences.length} categories
              applied
              {recommendations.data.collaborative.applied
                ? ` · collaborative support ≥ ${recommendations.data.collaborative.minSupport} users`
                : ''}
            </span>
          ) : null}
        </div>

        <p className="text-xs text-slate-500">
          Items you have already liked, saved, or disliked are kept out of the
          list so feedback does not repeat itself.
        </p>
      </section>

      {sessionExpired ? (
        <div
          role="alert"
          className="space-y-2 rounded-xl border border-amber-500/30 bg-amber-500/10 p-4 text-sm text-amber-100"
        >
          <p>Your session has expired. Sign in again to see your recommendations.</p>
          <Link to="/login" className="font-medium text-amber-200 underline">
            Sign in
          </Link>
        </div>
      ) : (
        <RecommendationResultsView
          idle={false}
          loading={recommendations.isPending}
          error={
            recommendations.isError
              ? describeApiError(recommendations.error)
              : null
          }
          response={recommendations.data ?? null}
          renderItemActions={renderActions}
        />
      )}
    </div>
  );
}
