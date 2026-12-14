import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { useAuth } from '../auth/useAuth';
import { FeedbackControls } from '../components/FeedbackControls';
import { fetchCatalog, fetchCategories } from '../lib/catalog';
import { fetchFeedback } from '../lib/profile';

const PAGE_SIZE = 6;

export function CatalogPage() {
  const [page, setPage] = useState(0);
  const [category, setCategory] = useState('');
  const { status } = useAuth();
  const authenticated = status === 'authenticated';

  const feedback = useQuery({
    queryKey: ['feedback'],
    queryFn: ({ signal }) => fetchFeedback(signal),
    enabled: authenticated,
  });

  const feedbackByItem = useMemo(
    () =>
      new Map((feedback.data ?? []).map((entry) => [entry.item.id, entry])),
    [feedback.data],
  );

  const categories = useQuery({
    queryKey: ['catalog', 'categories'],
    queryFn: ({ signal }) => fetchCategories(signal),
  });

  const catalog = useQuery({
    queryKey: ['catalog', 'items', page, category],
    queryFn: ({ signal }) =>
      fetchCatalog(
        {
          page,
          size: PAGE_SIZE,
          sort: 'title,asc',
          active: true,
          category: category || undefined,
        },
        signal,
      ),
  });

  return (
    <div className="space-y-8">
      <header className="space-y-3">
        <p className="text-sm font-semibold uppercase tracking-[0.2em] text-cyan-400">
          Catalog
        </p>
        <h1 className="text-3xl font-bold tracking-tight text-slate-50">
          Catalog browser
        </h1>
        <p className="max-w-2xl text-sm leading-relaxed text-slate-400">
          Read-only view of active PostgreSQL catalog items. Sign in to add
          explicit likes, dislikes, and saves; the public catalog and search
          remain available without an account.
        </p>
      </header>

      <div className="flex flex-wrap items-center gap-3">
        <label
          htmlFor="catalog-category"
          className="text-sm font-medium text-slate-300"
        >
          Category
        </label>
        <select
          id="catalog-category"
          value={category}
          onChange={(event) => {
            setCategory(event.target.value);
            setPage(0);
          }}
          className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-200 focus:border-cyan-400 focus:outline-none"
        >
          <option value="">All categories</option>
          {categories.data?.map((item) => (
            <option key={item.id} value={item.slug}>
              {item.name}
            </option>
          ))}
        </select>
        {catalog.data ? (
          <span className="text-sm text-slate-500">
            {catalog.data.totalElements} item
            {catalog.data.totalElements === 1 ? '' : 's'}
          </span>
        ) : null}
      </div>

      {catalog.isPending ? (
        <p className="text-sm text-slate-400">Loading catalog…</p>
      ) : null}

      {catalog.isError ? (
        <div
          role="alert"
          className="rounded-xl border border-red-500/30 bg-red-500/10 p-4 text-sm text-red-200"
        >
          The catalog could not be loaded. Confirm the backend is running on
          port 8081.
        </div>
      ) : null}

      {catalog.data && catalog.data.content.length === 0 ? (
        <p className="text-sm text-slate-400">
          No catalog items match this category.
        </p>
      ) : null}

      <ul className="grid gap-4 md:grid-cols-2">
        {catalog.data?.content.map((item) => (
          <li
            key={item.id}
            className="rounded-2xl border border-slate-800 bg-slate-900/60 p-5"
          >
            <div className="flex items-start justify-between gap-3">
              <h2 className="text-base font-semibold text-slate-100">
                {item.title}
              </h2>
              <span className="shrink-0 rounded-full bg-cyan-500/10 px-2.5 py-1 text-xs font-medium text-cyan-300 ring-1 ring-cyan-400/20">
                {item.categoryName}
              </span>
            </div>
            <p className="mt-2 text-sm text-slate-400">
              {item.releaseYear ?? 'Year unknown'}
              {item.active ? '' : ' · inactive'}
            </p>
            {item.tags.length > 0 ? (
              <ul className="mt-3 flex flex-wrap gap-2">
                {item.tags.map((tag) => (
                  <li
                    key={tag}
                    className="rounded-md bg-slate-800 px-2 py-1 text-xs text-slate-300"
                  >
                    {tag}
                  </li>
                ))}
              </ul>
            ) : null}
            {authenticated ? (
              <FeedbackControls
                itemId={item.id}
                entry={feedbackByItem.get(item.id)}
              />
            ) : (
              <p className="mt-3 text-xs text-slate-500">
                <Link to="/login" className="text-cyan-300 underline">
                  Sign in
                </Link>{' '}
                to like, dislike, or save this item.
              </p>
            )}
          </li>
        ))}
      </ul>

      {catalog.data && catalog.data.totalPages > 1 ? (
        <nav
          aria-label="Catalog pagination"
          className="flex items-center justify-between gap-4 border-t border-slate-800 pt-4"
        >
          <button
            type="button"
            disabled={page === 0}
            onClick={() => setPage((value) => Math.max(0, value - 1))}
            className="rounded-lg border border-slate-700 px-3 py-2 text-sm font-medium text-slate-200 transition-colors hover:border-slate-500 disabled:cursor-not-allowed disabled:opacity-40"
          >
            Previous
          </button>
          <span className="text-sm text-slate-500">
            Page {catalog.data.page + 1} of {catalog.data.totalPages}
          </span>
          <button
            type="button"
            disabled={page + 1 >= catalog.data.totalPages}
            onClick={() => setPage((value) => value + 1)}
            className="rounded-lg border border-slate-700 px-3 py-2 text-sm font-medium text-slate-200 transition-colors hover:border-slate-500 disabled:cursor-not-allowed disabled:opacity-40"
          >
            Next
          </button>
        </nav>
      ) : null}
    </div>
  );
}
