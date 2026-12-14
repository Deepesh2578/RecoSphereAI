import type { ReactNode } from 'react';
import type { CatalogItemSummary } from '../lib/catalog';
import type {
  RecommendationItem,
  RecommendationResponse,
} from '../lib/recommendations';

export interface RecommendationResultsViewProps {
  idle: boolean;
  loading: boolean;
  error: string | null;
  response: RecommendationResponse | null;
  /** Optional explicit-feedback controls or other per-item actions. */
  renderItemActions?: (item: CatalogItemSummary) => ReactNode;
}

const sourceLabels: Record<string, string> = {
  positive_item: 'Positive items',
  text_preference: 'Text preference',
  category_preference: 'Category preference',
  collaborative: 'Collaborative feedback',
};

const collaborativeReasonLabels: Record<string, string> = {
  no_positive_seeds: 'no positive seeds',
  insufficient_seeds: 'fewer than two positive seeds',
  feedback_volume_limit: 'feedback volume limit reached',
  no_supported_neighbors: 'no supported neighbors',
  all_suppressed: 'all candidates suppressed',
  query_timeout: 'query timed out',
  query_failed: 'query failed',
  not_evaluated: 'not evaluated',
};

function collaborativeReasonLabel(reason: string): string {
  return collaborativeReasonLabels[reason] ?? reason.replaceAll('_', ' ');
}

function signalLabels(entry: RecommendationItem): string[] {
  const labels: string[] = [];
  const { signals } = entry;

  if (signals.positiveSimilarity !== null) {
    labels.push(`Positive similarity ${signals.positiveSimilarity.toFixed(3)}`);
  }
  if (signals.textSimilarity !== null) {
    labels.push(`Text similarity ${signals.textSimilarity.toFixed(3)}`);
  }
  if (signals.negativeSimilarity !== null) {
    labels.push(`Negative similarity ${signals.negativeSimilarity.toFixed(3)}`);
  }
  if (signals.categoryMatch) {
    labels.push('Category match');
  }
  if (signals.negativePenaltyApplied) {
    labels.push('Negative penalty applied');
  }
  if (signals.discovery) {
    labels.push('Catalog discovery');
  }
  if (signals.contentScore !== null && signals.collaborativeApplied) {
    labels.push(`Content score ${signals.contentScore.toFixed(3)}`);
  }
  if (signals.collaborativeApplied && signals.collaborativeScore !== null) {
    labels.push(`Collaborative score ${signals.collaborativeScore.toFixed(3)}`);
  }
  if (signals.collaborativeApplied) {
    labels.push(
      `Support from ${signals.collaborativeSupport} other ${
        signals.collaborativeSupport === 1 ? 'user' : 'users'
      }`,
    );
  }
  return labels;
}

function strategyLabel(response: RecommendationResponse): string {
  if (response.strategy === 'similar') return 'Similar items';
  if (response.strategy === 'preferences') return 'Explicit preferences';
  if (response.strategy === 'hybrid') return 'Hybrid content + collaborative';
  if (response.strategy === 'collaborative') return 'Collaborative feedback';
  return 'Catalog discovery';
}

export function RecommendationResultsView({
  idle,
  loading,
  error,
  response,
  renderItemActions,
}: RecommendationResultsViewProps) {
  if (idle) {
    return (
      <p className="text-sm text-slate-400">
        Choose discovery, a source item, or explicit preferences, then request
        recommendations. Discovery is non-personalized; preference requests use
        only what you submit on this page.
      </p>
    );
  }

  if (loading && response === null) {
    return (
      <p role="status" className="text-sm text-slate-400">
        Building recommendations…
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
      {response.notice ? (
        <div
          role="status"
          className={[
            'rounded-xl border p-4 text-sm',
            response.fallback
              ? 'border-amber-500/30 bg-amber-500/10 text-amber-200'
              : 'border-slate-700 bg-slate-900/60 text-slate-300',
          ].join(' ')}
        >
          {response.notice}
        </div>
      ) : null}

      <div className="flex flex-wrap items-center gap-2 text-xs">
        <span className="rounded-full bg-cyan-500/10 px-2.5 py-1 font-medium text-cyan-300 ring-1 ring-cyan-400/20">
          {strategyLabel(response)}
        </span>
        <span className="rounded-full border border-slate-700 px-2.5 py-1 text-slate-400">
          {response.personalized ? 'Personalized to this request' : 'Non-personalized'}
        </span>
        {response.fallback ? (
          <span className="rounded-full border border-amber-500/30 px-2.5 py-1 text-amber-300">
            Fallback
          </span>
        ) : null}
        <span className="rounded-full border border-slate-700 px-2.5 py-1 text-slate-400">
          Diversity: {response.diversityApplied ? response.diversityMethod : 'off'}
        </span>
        {response.collaborative.applied ? (
          <span className="rounded-full border border-emerald-500/30 bg-emerald-500/10 px-2.5 py-1 text-emerald-300">
            Collaborative: applied
          </span>
        ) : response.collaborative.reason !== null &&
          response.collaborative.reason !== 'not_evaluated' ? (
          <span className="rounded-full border border-slate-700 px-2.5 py-1 text-slate-400">
            Collaborative: off ({collaborativeReasonLabel(response.collaborative.reason)})
          </span>
        ) : null}
        <span className="text-slate-500">
          {response.totalElements} result
          {response.totalElements === 1 ? '' : 's'}
        </span>
      </div>

      {response.collaborative.applied ? (
        <p className="text-xs leading-relaxed text-slate-500">
          Collaborative ranking uses aggregate explicit feedback from at least{' '}
          {response.collaborative.minSupport} other users. Individual users and
          raw feedback rows are never exposed.
        </p>
      ) : null}

      {response.content.length === 0 ? (
        <p className="text-sm text-slate-400">
          No items passed the relevance threshold. Fewer results are returned
          rather than filling the list with weak matches.
        </p>
      ) : (
        <ul className="grid gap-4 md:grid-cols-2">
          {response.content.map((entry) => (
            <li
              key={entry.item.id}
              className="rounded-2xl border border-slate-800 bg-slate-900/60 p-5"
            >
              <div className="flex items-start justify-between gap-3">
                <div className="min-w-0">
                  <p className="text-xs font-semibold uppercase tracking-[0.16em] text-slate-500">
                    Rank #{entry.rank}
                    {entry.score !== null
                      ? ` · score ${entry.score.toFixed(3)}`
                      : ' · unranked'}
                  </p>
                  <h2 className="mt-1 text-base font-semibold text-slate-100">
                    {entry.item.title}
                  </h2>
                </div>
                <span className="shrink-0 rounded-full bg-cyan-500/10 px-2.5 py-1 text-xs font-medium text-cyan-300 ring-1 ring-cyan-400/20">
                  {entry.item.categoryName}
                </span>
              </div>

              <p className="mt-2 text-sm text-slate-400">
                {entry.item.releaseYear ?? 'Year unknown'}
              </p>

              {entry.item.tags.length > 0 ? (
                <ul className="mt-3 flex flex-wrap gap-2">
                  {entry.item.tags.map((tag) => (
                    <li
                      key={tag}
                      className="rounded-md bg-slate-800 px-2 py-1 text-xs text-slate-300"
                    >
                      {tag}
                    </li>
                  ))}
                </ul>
              ) : null}

              {entry.reasons.length > 0 ? (
                <ul className="mt-3 space-y-1 text-sm leading-relaxed text-slate-300">
                  {entry.reasons.map((reason) => (
                    <li key={reason}>{reason}</li>
                  ))}
                </ul>
              ) : null}

              <ul className="mt-3 flex flex-wrap gap-2">
                {signalLabels(entry).map((label) => (
                  <li
                    key={label}
                    className="rounded-md border border-slate-700 px-2 py-1 text-xs text-slate-400"
                  >
                    {label}
                  </li>
                ))}
                {entry.signals.sources.map((source) => (
                  <li
                    key={`source-${source}`}
                    className="rounded-md border border-cyan-400/20 bg-cyan-500/5 px-2 py-1 text-xs text-cyan-300"
                  >
                    {sourceLabels[source] ?? source}
                  </li>
                ))}
              </ul>
              {renderItemActions ? (
                <div className="mt-3 border-t border-slate-800 pt-3">
                  {renderItemActions(entry.item)}
                </div>
              ) : null}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
