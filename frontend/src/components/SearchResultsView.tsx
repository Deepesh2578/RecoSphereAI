import type { SearchResultItem, SearchResponse } from '../lib/search';

export interface SearchResultsViewProps {
  idle: boolean;
  loading: boolean;
  error: string | null;
  response: SearchResponse | null;
  onPageChange: (page: number) => void;
}

function signalLabels(result: SearchResultItem): string[] {
  const labels: string[] = [];
  if (result.signals.semanticRank !== null) {
    labels.push(`Semantic rank ${result.signals.semanticRank}`);
  }
  if (result.signals.lexicalRank !== null) {
    labels.push(`Lexical rank ${result.signals.lexicalRank}`);
  }
  if (result.signals.semanticSimilarity !== null) {
    labels.push(`Similarity ${result.signals.semanticSimilarity.toFixed(3)}`);
  }
  return labels;
}

export function SearchResultsView({
  idle,
  loading,
  error,
  response,
  onPageChange,
}: SearchResultsViewProps) {
  if (idle) {
    return (
      <p className="text-sm text-slate-400">
        Type a query to search the catalog. Semantic mode finds related ideas;
        lexical mode matches words; hybrid combines both.
      </p>
    );
  }

  if (loading && response === null) {
    return (
      <p role="status" className="text-sm text-slate-400">
        Searching…
      </p>
    );
  }

  if (error) {
    return (
      <div
        role="alert"
        className="rounded-xl border border-red-500/30 bg-red-500/10 p-4 text-sm text-red-200"
      >
        {error}
      </div>
    );
  }

  if (response === null) {
    return null;
  }

  return (
    <div className="space-y-4">
      {response.degraded && response.notice ? (
        <div
          role="status"
          className="rounded-xl border border-amber-500/30 bg-amber-500/10 p-4 text-sm text-amber-200"
        >
          {response.notice}
        </div>
      ) : null}

      {response.content.length === 0 ? (
        <p className="text-sm text-slate-400">
          No active catalog items match “{response.query}”. Try a broader query
          or another mode.
        </p>
      ) : (
        <ul className="grid gap-4 md:grid-cols-2">
          {response.content.map((result) => (
            <li
              key={result.item.id}
              className="rounded-2xl border border-slate-800 bg-slate-900/60 p-5"
            >
              <div className="flex items-start justify-between gap-3">
                <div className="min-w-0">
                  <p className="text-xs font-semibold uppercase tracking-[0.16em] text-slate-500">
                    Rank #{result.rank}
                  </p>
                  <h2 className="mt-1 text-base font-semibold text-slate-100">
                    {result.item.title}
                  </h2>
                </div>
                <span className="shrink-0 rounded-full bg-cyan-500/10 px-2.5 py-1 text-xs font-medium text-cyan-300 ring-1 ring-cyan-400/20">
                  {result.item.categoryName}
                </span>
              </div>

              <p className="mt-2 text-sm text-slate-400">
                {result.item.releaseYear ?? 'Year unknown'}
              </p>

              {result.item.tags.length > 0 ? (
                <ul className="mt-3 flex flex-wrap gap-2">
                  {result.item.tags.map((tag) => (
                    <li
                      key={tag}
                      className="rounded-md bg-slate-800 px-2 py-1 text-xs text-slate-300"
                    >
                      {tag}
                    </li>
                  ))}
                </ul>
              ) : null}

              <p className="mt-3 text-sm leading-relaxed text-slate-300">
                {result.explanation}
              </p>

              <ul className="mt-3 flex flex-wrap gap-2">
                {signalLabels(result).map((label) => (
                  <li
                    key={label}
                    className="rounded-md border border-slate-700 px-2 py-1 text-xs text-slate-400"
                  >
                    {label}
                  </li>
                ))}
              </ul>
            </li>
          ))}
        </ul>
      )}

      {response.totalPages > 1 ? (
        <nav
          aria-label="Search pagination"
          className="flex items-center justify-between gap-4 border-t border-slate-800 pt-4"
        >
          <button
            type="button"
            disabled={response.page === 0}
            onClick={() => onPageChange(Math.max(0, response.page - 1))}
            className="rounded-lg border border-slate-700 px-3 py-2 text-sm font-medium text-slate-200 transition-colors hover:border-slate-500 disabled:cursor-not-allowed disabled:opacity-40"
          >
            Previous
          </button>
          <span className="text-sm text-slate-500">
            Page {response.page + 1} of {response.totalPages} ·{' '}
            {response.totalElements} candidate
            {response.totalElements === 1 ? '' : 's'}
          </span>
          <button
            type="button"
            disabled={response.page + 1 >= response.totalPages}
            onClick={() => onPageChange(response.page + 1)}
            className="rounded-lg border border-slate-700 px-3 py-2 text-sm font-medium text-slate-200 transition-colors hover:border-slate-500 disabled:cursor-not-allowed disabled:opacity-40"
          >
            Next
          </button>
        </nav>
      ) : null}
    </div>
  );
}
