import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { RecommendationResultsView } from '../components/RecommendationResultsView';
import { fetchCatalog, fetchCategories } from '../lib/catalog';
import {
  fetchDiscovery,
  fetchRecommendations,
  fetchSimilarItems,
  RecommendationApiError,
  validatePreferences,
  type RecommendationPreferences,
} from '../lib/recommendations';

const DEFAULT_LIMIT = 10;
const PICKER_PAGE_SIZE = 100;

type Mode = 'discover' | 'similar' | 'preferences';

interface SubmittedRequest {
  mode: Mode;
  category: string;
  similarItemId: string;
  positiveItemIds: string[];
  negativeItemIds: string[];
  categoryPreferences: string[];
  textPreference: string;
  limit: number;
  diversity: boolean;
}

function describeError(error: unknown): string {
  if (error instanceof RecommendationApiError) {
    if (error.status === 503) {
      return `${error.message} Confirm Ollama, PostgreSQL, and the backend are running.`;
    }
    return error.message;
  }
  return 'The recommendation service could not be reached. Confirm the backend is running on port 8081.';
}

function toggle(list: string[], value: string): string[] {
  return list.includes(value)
    ? list.filter((entry) => entry !== value)
    : [...list, value];
}

export function RecommendationsPage() {
  const [mode, setMode] = useState<Mode>('discover');
  const [category, setCategory] = useState('');
  const [similarItemId, setSimilarItemId] = useState('');
  const [positiveItemIds, setPositiveItemIds] = useState<string[]>([]);
  const [negativeItemIds, setNegativeItemIds] = useState<string[]>([]);
  const [categoryPreferences, setCategoryPreferences] = useState<string[]>([]);
  const [textPreference, setTextPreference] = useState('');
  const [limit, setLimit] = useState(DEFAULT_LIMIT);
  const [diversity, setDiversity] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [submitted, setSubmitted] = useState<SubmittedRequest | null>(null);

  const categories = useQuery({
    queryKey: ['catalog', 'categories'],
    queryFn: ({ signal }) => fetchCategories(signal),
  });

  // The picker is bounded to one page of active items so the browser never
  // loads an unbounded catalog into memory.
  const catalog = useQuery({
    queryKey: ['catalog', 'items', 'recommendation-picker'],
    queryFn: ({ signal }) =>
      fetchCatalog(
        {
          page: 0,
          size: PICKER_PAGE_SIZE,
          sort: 'title,asc',
          active: true,
        },
        signal,
      ),
  });

  const pickerItems = useMemo(
    () => catalog.data?.content ?? [],
    [catalog.data],
  );

  const recommendations = useQuery({
    queryKey: ['recommendations', submitted ? JSON.stringify(submitted) : 'idle'],
    enabled: submitted !== null,
    retry: false,
    queryFn: ({ signal }) => {
      const request = submitted as SubmittedRequest;
      const listOptions = {
        category: request.category || undefined,
        limit: request.limit,
        diversity: request.diversity,
      };

      if (request.mode === 'discover') {
        return fetchDiscovery(listOptions, signal);
      }
      if (request.mode === 'similar') {
        return fetchSimilarItems(request.similarItemId, listOptions, signal);
      }

      const preferences: RecommendationPreferences = {
        positiveItemIds: request.positiveItemIds,
        negativeItemIds: request.negativeItemIds,
        categoryPreferences: request.categoryPreferences,
        textPreference: request.textPreference || undefined,
        limit: request.limit,
        diversity: request.diversity,
      };
      return fetchRecommendations(preferences, signal);
    },
  });

  function submit() {
    if (mode === 'similar' && similarItemId.trim().length === 0) {
      setFormError('Choose a source item for similar-item recommendations.');
      return;
    }

    const preferences: RecommendationPreferences = {
      positiveItemIds,
      negativeItemIds,
      categoryPreferences,
      textPreference,
      limit,
      diversity,
    };
    const validation = validatePreferences(preferences);
    if (validation) {
      setFormError(validation);
      return;
    }

    setFormError(null);
    setSubmitted({
      mode,
      category,
      similarItemId,
      positiveItemIds,
      negativeItemIds,
      categoryPreferences,
      textPreference: textPreference.trim(),
      limit,
      diversity,
    });
  }

  return (
    <div className="space-y-8">
      <header className="space-y-3">
        <p className="text-sm font-semibold uppercase tracking-[0.2em] text-cyan-400">
          Phase 6 · Recommendations
        </p>
        <h1 className="text-3xl font-bold tracking-tight text-slate-50">
          Content-based recommendations
        </h1>
        <p className="max-w-2xl text-sm leading-relaxed text-slate-400">
          Recommendations use stored catalog embeddings and the preferences you
          enter here. Preferences are request-scoped: they are sent to the
          backend, used for this request, and never saved or linked to an
          account. Sign in and use{' '}
          <Link to="/for-you" className="text-cyan-300 underline">
            For you
          </Link>{' '}
          for recommendations built from your stored profile.
        </p>
      </header>

      <section className="space-y-5 rounded-2xl border border-slate-800 bg-slate-900/40 p-5">
        <div className="space-y-2">
          <span className="text-sm font-medium text-slate-300">Mode</span>
          <div className="flex flex-wrap gap-2">
            {(
              [
                ['discover', 'Discover catalog'],
                ['similar', 'Similar to an item'],
                ['preferences', 'Explicit preferences'],
              ] as const
            ).map(([value, label]) => (
              <button
                key={value}
                type="button"
                onClick={() => {
                  setMode(value);
                  setFormError(null);
                }}
                aria-pressed={mode === value}
                className={[
                  'rounded-lg px-3 py-2 text-sm font-medium transition-colors',
                  mode === value
                    ? 'bg-cyan-500/15 text-cyan-200 ring-1 ring-cyan-400/30'
                    : 'border border-slate-700 text-slate-300 hover:border-slate-500',
                ].join(' ')}
              >
                {label}
              </button>
            ))}
          </div>
        </div>

        {mode === 'discover' ? (
          <p className="text-sm text-slate-400">
            Discovery is non-personalized. It orders active items
            deterministically by category and release year, so it works even
            with no preferences or missing embeddings.
          </p>
        ) : null}

        {mode === 'similar' ? (
          <div className="space-y-1">
            <label
              htmlFor="recommendation-source"
              className="text-sm font-medium text-slate-300"
            >
              Source item
            </label>
            <select
              id="recommendation-source"
              value={similarItemId}
              onChange={(event) => setSimilarItemId(event.target.value)}
              className="w-full max-w-xl rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-200 focus:border-cyan-400 focus:outline-none"
            >
              <option value="">Choose an item…</option>
              {pickerItems.map((item) => (
                <option key={item.id} value={item.id}>
                  {item.title} · {item.categoryName}
                </option>
              ))}
            </select>
            <p className="text-xs text-slate-500">
              Similar-item results are item-relative, not user-personalized.
            </p>
          </div>
        ) : null}

        {mode === 'preferences' ? (
          <div className="space-y-5">
            <div className="space-y-1">
              <label
                htmlFor="recommendation-text"
                className="text-sm font-medium text-slate-300"
              >
                Describe what you want (optional)
              </label>
              <input
                id="recommendation-text"
                type="text"
                value={textPreference}
                maxLength={500}
                placeholder="Try “coastal mystery with a quiet atmosphere”"
                onChange={(event) => setTextPreference(event.target.value)}
                className="w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-100 placeholder:text-slate-500 focus:border-cyan-400 focus:outline-none"
              />
            </div>

            <fieldset className="space-y-2">
              <legend className="text-sm font-medium text-slate-300">
                Preferred categories (optional)
              </legend>
              <div className="flex flex-wrap gap-2">
                {categories.data?.map((entry) => {
                  const checked = categoryPreferences.includes(entry.slug);
                  return (
                    <label
                      key={entry.id}
                      className={[
                        'cursor-pointer rounded-lg border px-3 py-2 text-sm',
                        checked
                          ? 'border-cyan-400/40 bg-cyan-500/10 text-cyan-200'
                          : 'border-slate-700 text-slate-300',
                      ].join(' ')}
                    >
                      <input
                        type="checkbox"
                        className="sr-only"
                        checked={checked}
                        onChange={() =>
                          setCategoryPreferences((current) =>
                            toggle(current, entry.slug),
                          )
                        }
                      />
                      {entry.name}
                    </label>
                  );
                })}
              </div>
            </fieldset>

            <div className="grid gap-5 md:grid-cols-2">
              <fieldset className="space-y-2">
                <legend className="text-sm font-medium text-slate-300">
                  Positive items (optional)
                </legend>
                <div className="max-h-56 space-y-1 overflow-y-auto rounded-lg border border-slate-800 p-3">
                  {pickerItems.map((item) => {
                    const checked = positiveItemIds.includes(item.id);
                    const blocked = negativeItemIds.includes(item.id);
                    return (
                      <label
                        key={item.id}
                        className={[
                          'flex items-center gap-2 text-sm',
                          blocked ? 'text-slate-600' : 'text-slate-300',
                        ].join(' ')}
                      >
                        <input
                          type="checkbox"
                          checked={checked}
                          disabled={blocked}
                          onChange={() =>
                            setPositiveItemIds((current) =>
                              toggle(current, item.id),
                            )
                          }
                        />
                        <span className="truncate">
                          {item.title} · {item.categoryName}
                        </span>
                      </label>
                    );
                  })}
                </div>
              </fieldset>

              <fieldset className="space-y-2">
                <legend className="text-sm font-medium text-slate-300">
                  Negative items (optional)
                </legend>
                <div className="max-h-56 space-y-1 overflow-y-auto rounded-lg border border-slate-800 p-3">
                  {pickerItems.map((item) => {
                    const checked = negativeItemIds.includes(item.id);
                    const blocked = positiveItemIds.includes(item.id);
                    return (
                      <label
                        key={item.id}
                        className={[
                          'flex items-center gap-2 text-sm',
                          blocked ? 'text-slate-600' : 'text-slate-300',
                        ].join(' ')}
                      >
                        <input
                          type="checkbox"
                          checked={checked}
                          disabled={blocked}
                          onChange={() =>
                            setNegativeItemIds((current) =>
                              toggle(current, item.id),
                            )
                          }
                        />
                        <span className="truncate">
                          {item.title} · {item.categoryName}
                        </span>
                      </label>
                    );
                  })}
                </div>
              </fieldset>
            </div>
          </div>
        ) : null}

        <div className="grid gap-3 sm:grid-cols-3">
          <div className="space-y-1">
            <label
              htmlFor="recommendation-category"
              className="text-sm font-medium text-slate-300"
            >
              Limit to category (optional)
            </label>
            <select
              id="recommendation-category"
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
              htmlFor="recommendation-limit"
              className="text-sm font-medium text-slate-300"
            >
              Results
            </label>
            <input
              id="recommendation-limit"
              type="number"
              min={1}
              max={50}
              value={limit}
              onChange={(event) => setLimit(Number(event.target.value))}
              className="w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-200 focus:border-cyan-400 focus:outline-none"
            />
          </div>

          <label className="flex items-end gap-2 pb-2 text-sm text-slate-300">
            <input
              type="checkbox"
              checked={diversity}
              onChange={(event) => setDiversity(event.target.checked)}
            />
            Diversify (MMR)
          </label>
        </div>

        {formError ? (
          <p role="alert" className="text-sm text-red-300">
            {formError}
          </p>
        ) : null}

        <button
          type="button"
          onClick={submit}
          className="rounded-lg bg-cyan-500 px-4 py-2 text-sm font-semibold text-slate-950 transition-colors hover:bg-cyan-400"
        >
          Get recommendations
        </button>
      </section>

      <div className="flex flex-wrap items-center gap-3">
        {recommendations.data ? (
          <span className="text-sm text-slate-500">
            {recommendations.data.totalElements} result
            {recommendations.data.totalElements === 1 ? '' : 's'} ·{' '}
            {recommendations.data.strategy} strategy
          </span>
        ) : null}
        {submitted && recommendations.isFetching ? (
          <span role="status" className="text-sm text-cyan-300">
            Updating…
          </span>
        ) : null}
      </div>

      <RecommendationResultsView
        idle={submitted === null}
        loading={submitted !== null && recommendations.isPending}
        error={
          submitted !== null && recommendations.isError
            ? describeError(recommendations.error)
            : null
        }
        response={submitted !== null ? (recommendations.data ?? null) : null}
      />
    </div>
  );
}
