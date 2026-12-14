import { useMutation, useQueryClient } from '@tanstack/react-query';
import { describeApiError } from '../lib/api';
import {
  sendFeedback,
  type FeedbackAction,
  type FeedbackEntry,
} from '../lib/profile';

export interface FeedbackControlsProps {
  itemId: string;
  entry?: FeedbackEntry;
}

function buttonClass(active: boolean, tone: 'positive' | 'negative' | 'neutral') {
  if (!active) {
    return 'rounded-md border border-slate-700 px-2 py-1 text-xs text-slate-300 transition-colors hover:border-slate-500 disabled:cursor-not-allowed disabled:opacity-50';
  }
  if (tone === 'positive') {
    return 'rounded-md border border-cyan-400/40 bg-cyan-500/15 px-2 py-1 text-xs font-medium text-cyan-200 disabled:cursor-not-allowed disabled:opacity-50';
  }
  if (tone === 'negative') {
    return 'rounded-md border border-red-400/40 bg-red-500/15 px-2 py-1 text-xs font-medium text-red-200 disabled:cursor-not-allowed disabled:opacity-50';
  }
  return 'rounded-md border border-amber-400/40 bg-amber-500/15 px-2 py-1 text-xs font-medium text-amber-200 disabled:cursor-not-allowed disabled:opacity-50';
}

/**
 * Explicit like/dislike/save controls. One row per item is stored, so pressing
 * an active control removes all feedback for that item (the documented
 * normalization). Nothing here tracks views or clicks.
 */
export function FeedbackControls({ itemId, entry }: FeedbackControlsProps) {
  const queryClient = useQueryClient();
  const mutation = useMutation({
    mutationFn: (action: FeedbackAction) => sendFeedback(itemId, action),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['feedback'] }),
        queryClient.invalidateQueries({ queryKey: ['preferences'] }),
        queryClient.invalidateQueries({ queryKey: ['personalized'] }),
      ]);
    },
  });

  const liked = entry?.sentiment === 'LIKE';
  const disliked = entry?.sentiment === 'DISLIKE';
  const saved = entry?.saved ?? false;
  const pending = mutation.isPending;

  function apply(action: FeedbackAction) {
    mutation.mutate(action);
  }

  return (
    <div className="mt-3 space-y-2">
      <div className="flex flex-wrap items-center gap-2">
        <button
          type="button"
          aria-pressed={liked}
          disabled={pending}
          title={liked ? 'Remove all feedback for this item' : 'Like this item'}
          onClick={() => apply(liked ? 'REMOVE_FEEDBACK' : 'LIKE')}
          className={buttonClass(liked, 'positive')}
        >
          Like
        </button>
        <button
          type="button"
          aria-pressed={disliked}
          disabled={pending}
          title={
            disliked ? 'Remove all feedback for this item' : 'Dislike this item'
          }
          onClick={() => apply(disliked ? 'REMOVE_FEEDBACK' : 'DISLIKE')}
          className={buttonClass(disliked, 'negative')}
        >
          Dislike
        </button>
        <button
          type="button"
          aria-pressed={saved}
          disabled={pending}
          title={saved ? 'Remove all feedback for this item' : 'Save this item'}
          onClick={() => apply(saved ? 'REMOVE_FEEDBACK' : 'SAVE')}
          className={buttonClass(saved, 'neutral')}
        >
          {saved ? 'Saved' : 'Save'}
        </button>
        {entry ? (
          <button
            type="button"
            disabled={pending}
            title="Remove all explicit feedback for this item"
            onClick={() => apply('REMOVE_FEEDBACK')}
            className="rounded-md border border-slate-700 px-2 py-1 text-xs text-slate-400 transition-colors hover:border-slate-500 disabled:cursor-not-allowed disabled:opacity-50"
          >
            Clear
          </button>
        ) : null}
      </div>
      {mutation.isError ? (
        <p role="alert" className="text-xs text-red-300">
          {describeApiError(mutation.error)}
        </p>
      ) : null}
    </div>
  );
}
