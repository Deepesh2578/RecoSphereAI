import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { SearchResultsView } from '../components/SearchResultsView';
import { fetchCategories } from '../lib/catalog';
import {
  fetchSearch,
  SearchApiError,
  type SearchMode,
} from '../lib/search';
import { useDebouncedValue } from '../lib/useDebouncedValue';

const PAGE_SIZE = 10;

function describeError(error: unknown): string {
  if (error instanceof SearchApiError) {
    if (error.status === 503) {
      return `${error.message} Confirm Ollama, PostgreSQL, and the backend are running.`;
    }
    return error.message;
  }
  return 'The search service could not be reached. Confirm the backend is running on port 8081.';
}

export function SearchPage() {
  const [query, setQuery] = useState('');
  const [mode, setMode] = useState<SearchMode>('hybrid');
  const [category, setCategory] = useState('');
  const [page, setPage] = useState(0);

  const debouncedQuery = useDebouncedValue(query, 300);
  const normalizedQuery = debouncedQuery.trim();
  const enabled = normalizedQuery.length > 0;

  const categories = useQuery({
    queryKey: ['catalog', 'categories'],
    queryFn: ({ signal }) => fetchCategories(signal),
  });

  const search = useQuery({
    queryKey: ['search', normalizedQuery, mode, category, page],
    queryFn: ({ signal }) =>
      fetchSearch(
        {
          q: normalizedQuery,
          mode,
          category: category || undefined,
          active: true,
          page,
          size: PAGE_SIZE,
        },
        signal,
      ),
    enabled,
    // A failed embedding request should surface immediately instead of
    // launching repeated Ollama calls.
    retry: false,
  });

  return (
    <div className="space-y-8">
      <header className="space-y-3">
        <p className="text-sm font-semibold uppercase tracking-[0.2em] text-cyan-400">
          Phase 5 · Search
        </p>
        <h1 className="text-3xl font-bold tracking-tight text-slate-50">
          Hybrid search
        </h1>
        <p className="max-w-2xl text-sm leading-relaxed text-slate-400">
          Semantic retrieval uses the same local embedding model as the catalog.
          Lexical retrieval uses PostgreSQL full-text search. Hybrid mode fuses
          both ranked lists and explains which signals matched each result.
        </p>
      </header>

      <div className="grid gap-3 md:grid-cols-[minmax(0,1fr)_11rem_11rem]">
        <div className="space-y-1">
          <label htmlFor="search-query" className="text-sm font-medium text-slate-300">
            Query
          </label>
          <input
            id="search-query"
            type="search"
            value={query}
            autoComplete="off"
            placeholder="Try “a game about restoring a lighthouse”"
            onChange={(event) => {
              setQuery(event.target.value);
              setPage(0);
            }}
            className="w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-100 placeholder:text-slate-500 focus:border-cyan-400 focus:outline-none"
          />
        </div>

        <div className="space-y-1">
          <label htmlFor="search-mode" className="text-sm font-medium text-slate-300">
            Mode
          </label>
          <select
            id="search-mode"
            value={mode}
            onChange={(event) => {
              setMode(event.target.value as SearchMode);
              setPage(0);
            }}
            className="w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-200 focus:border-cyan-400 focus:outline-none"
          >
            <option value="hybrid">Hybrid</option>
            <option value="semantic">Semantic</option>
            <option value="lexical">Lexical</option>
          </select>
        </div>

        <div className="space-y-1">
          <label htmlFor="search-category" className="text-sm font-medium text-slate-300">
            Category
          </label>
          <select
            id="search-category"
            value={category}
            onChange={(event) => {
              setCategory(event.target.value);
              setPage(0);
            }}
            className="w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-200 focus:border-cyan-400 focus:outline-none"
          >
            <option value="">All categories</option>
            {categories.data?.map((item) => (
              <option key={item.id} value={item.slug}>
                {item.name}
              </option>
            ))}
          </select>
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-3">
        {search.data ? (
          <span className="text-sm text-slate-500">
            {search.data.totalElements} candidate
            {search.data.totalElements === 1 ? '' : 's'} · {search.data.mode} mode
          </span>
        ) : null}
        {enabled && search.isFetching ? (
          <span role="status" className="text-sm text-cyan-300">
            Updating…
          </span>
        ) : null}
      </div>

      <SearchResultsView
        idle={!enabled}
        loading={enabled && search.isPending}
        error={enabled && search.isError ? describeError(search.error) : null}
        response={enabled ? (search.data ?? null) : null}
        onPageChange={setPage}
      />
    </div>
  );
}
