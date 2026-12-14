import { useMemo, useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useNavigate } from 'react-router';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useAuth } from '../auth/useAuth';
import { describeApiError } from '../lib/api';
import { deleteAccount, MIN_PASSWORD_LENGTH } from '../lib/auth';
import { fetchCategories, type Category } from '../lib/catalog';
import {
  clearPreferences,
  fetchFeedback,
  fetchPreferences,
  removeFeedback,
  updatePreferences,
  MAX_CATEGORY_PREFERENCES,
  MAX_TEXT_PREFERENCE_LENGTH,
  type FeedbackEntry,
  type UserPreferences,
} from '../lib/profile';

const inputClass =
  'w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-100 placeholder:text-slate-500 focus:border-cyan-400 focus:outline-none';
const secondaryButtonClass =
  'rounded-lg border border-slate-700 px-3 py-2 text-sm font-medium text-slate-200 transition-colors hover:border-slate-500 disabled:cursor-not-allowed disabled:opacity-50';

function formatTimestamp(value: string): string {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString();
}

interface PreferencesEditorProps {
  preferences: UserPreferences;
  categories: Category[] | undefined;
  onNotice: (message: string) => void;
  onError: (message: string) => void;
}

/**
 * Draft state is initialized from the loaded preferences. The parent keys this
 * component on the stored update timestamp, so a save or clear starts from the
 * newly persisted values without copying query data into state in an effect.
 */
function PreferencesEditor({
  preferences,
  categories,
  onNotice,
  onError,
}: PreferencesEditorProps) {
  const queryClient = useQueryClient();
  const [selectedCategories, setSelectedCategories] = useState<string[]>(
    preferences.categories.map((category) => category.slug),
  );
  const [textPreference, setTextPreference] = useState(
    preferences.textPreference ?? '',
  );

  const saveMutation = useMutation({
    mutationFn: () =>
      updatePreferences({
        categoryPreferences: selectedCategories,
        textPreference: textPreference.trim() || null,
      }),
    onSuccess: (data) => {
      queryClient.setQueryData(['preferences'], data);
      void queryClient.invalidateQueries({ queryKey: ['personalized'] });
      onNotice('Preferences saved.');
    },
    onError: (failure) => onError(describeApiError(failure)),
  });

  const clearMutation = useMutation({
    mutationFn: clearPreferences,
    onSuccess: async () => {
      setSelectedCategories([]);
      setTextPreference('');
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['preferences'] }),
        queryClient.invalidateQueries({ queryKey: ['personalized'] }),
      ]);
      onNotice('Stored category and text preferences cleared.');
    },
    onError: (failure) => onError(describeApiError(failure)),
  });

  function toggleCategory(slug: string) {
    setSelectedCategories((current) => {
      if (current.includes(slug)) {
        return current.filter((entry) => entry !== slug);
      }
      if (current.length >= MAX_CATEGORY_PREFERENCES) {
        return current;
      }
      return [...current, slug];
    });
  }

  function handleSave(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    saveMutation.mutate();
  }

  return (
    <section className="space-y-4 rounded-2xl border border-slate-800 bg-slate-900/40 p-5">
      <div>
        <h2 className="text-base font-semibold text-slate-100">
          Category and text preferences
        </h2>
        <p className="mt-1 text-xs text-slate-500">
          Saving replaces the stored profile. Clear removes categories and text
          but leaves item feedback untouched.
        </p>
      </div>

      <form onSubmit={handleSave} className="space-y-5">
        <div className="space-y-1">
          <label
            htmlFor="preference-text"
            className="text-sm font-medium text-slate-300"
          >
            Describe what you want (optional)
          </label>
          <textarea
            id="preference-text"
            value={textPreference}
            maxLength={MAX_TEXT_PREFERENCE_LENGTH}
            rows={3}
            placeholder="Quiet coastal mysteries with a slow pace…"
            onChange={(event) => setTextPreference(event.target.value)}
            className={inputClass}
          />
          <p className="text-xs text-slate-500">
            {textPreference.length}/{MAX_TEXT_PREFERENCE_LENGTH} characters.
            Stored for your account only and never written to logs.
          </p>
        </div>

        <fieldset className="space-y-2">
          <legend className="text-sm font-medium text-slate-300">
            Preferred categories (optional, up to {MAX_CATEGORY_PREFERENCES})
          </legend>
          <div className="flex flex-wrap gap-2">
            {categories?.map((category) => {
              const checked = selectedCategories.includes(category.slug);
              const disabled =
                !checked &&
                selectedCategories.length >= MAX_CATEGORY_PREFERENCES;
              return (
                <label
                  key={category.id}
                  className={[
                    'cursor-pointer rounded-lg border px-3 py-2 text-sm',
                    checked
                      ? 'border-cyan-400/40 bg-cyan-500/10 text-cyan-200'
                      : disabled
                        ? 'cursor-not-allowed border-slate-800 text-slate-600'
                        : 'border-slate-700 text-slate-300',
                  ].join(' ')}
                >
                  <input
                    type="checkbox"
                    className="sr-only"
                    checked={checked}
                    disabled={disabled}
                    onChange={() => toggleCategory(category.slug)}
                  />
                  {category.name}
                </label>
              );
            })}
          </div>
        </fieldset>

        <div className="flex flex-wrap gap-3">
          <button
            type="submit"
            disabled={saveMutation.isPending}
            className="rounded-lg bg-cyan-500 px-4 py-2 text-sm font-semibold text-slate-950 transition-colors hover:bg-cyan-400 disabled:cursor-not-allowed disabled:opacity-60"
          >
            {saveMutation.isPending ? 'Saving…' : 'Save preferences'}
          </button>
          <button
            type="button"
            disabled={clearMutation.isPending}
            onClick={() => clearMutation.mutate()}
            className={secondaryButtonClass}
          >
            {clearMutation.isPending ? 'Clearing…' : 'Clear preferences'}
          </button>
        </div>
      </form>

      <p className="text-xs text-slate-500">
        {preferences.positiveItemIds.length} positive item signal
        {preferences.positiveItemIds.length === 1 ? '' : 's'} ·{' '}
        {preferences.negativeItemIds.length} negative · last updated{' '}
        {preferences.updatedAt
          ? formatTimestamp(preferences.updatedAt)
          : 'never'}
      </p>
    </section>
  );
}

interface FeedbackGroupProps {
  title: string;
  description: string;
  entries: FeedbackEntry[];
  removing: boolean;
  onRemove: (itemId: string) => void;
}

function FeedbackGroup({
  title,
  description,
  entries,
  removing,
  onRemove,
}: FeedbackGroupProps) {
  return (
    <section className="space-y-3 rounded-2xl border border-slate-800 bg-slate-900/40 p-5">
      <div>
        <h2 className="text-base font-semibold text-slate-100">{title}</h2>
        <p className="mt-1 text-xs text-slate-500">{description}</p>
      </div>
      {entries.length === 0 ? (
        <p className="text-sm text-slate-400">Nothing here yet.</p>
      ) : (
        <ul className="space-y-2">
          {entries.map((entry) => (
            <li
              key={`${title}-${entry.item.id}`}
              className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-800 px-3 py-2"
            >
              <div className="min-w-0">
                <p className="truncate text-sm font-medium text-slate-200">
                  {entry.item.title}
                </p>
                <p className="text-xs text-slate-500">
                  {entry.item.categoryName} · updated{' '}
                  {formatTimestamp(entry.updatedAt)}
                </p>
              </div>
              <button
                type="button"
                disabled={removing}
                onClick={() => onRemove(entry.item.id)}
                className="rounded-md border border-slate-700 px-2 py-1 text-xs text-slate-300 transition-colors hover:border-red-400/60 hover:text-red-200 disabled:cursor-not-allowed disabled:opacity-50"
              >
                Remove
              </button>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

export function ProfilePage() {
  const { user, signOut } = useAuth();
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const categoriesQuery = useQuery({
    queryKey: ['catalog', 'categories'],
    queryFn: ({ signal }) => fetchCategories(signal),
  });
  const preferencesQuery = useQuery({
    queryKey: ['preferences'],
    queryFn: ({ signal }) => fetchPreferences(signal),
  });
  const feedbackQuery = useQuery({
    queryKey: ['feedback'],
    queryFn: ({ signal }) => fetchFeedback(signal),
  });

  const [notice, setNotice] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [deletionVisible, setDeletionVisible] = useState(false);
  const [deletionPassword, setDeletionPassword] = useState('');

  const savedEntries = useMemo(
    () => (feedbackQuery.data ?? []).filter((entry) => entry.saved),
    [feedbackQuery.data],
  );
  const likedEntries = useMemo(
    () =>
      (feedbackQuery.data ?? []).filter((entry) => entry.sentiment === 'LIKE'),
    [feedbackQuery.data],
  );
  const dislikedEntries = useMemo(
    () =>
      (feedbackQuery.data ?? []).filter(
        (entry) => entry.sentiment === 'DISLIKE',
      ),
    [feedbackQuery.data],
  );

  const removeMutation = useMutation({
    mutationFn: (itemId: string) => removeFeedback(itemId),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['feedback'] }),
        queryClient.invalidateQueries({ queryKey: ['preferences'] }),
        queryClient.invalidateQueries({ queryKey: ['personalized'] }),
      ]);
      setNotice('Feedback removed for that item.');
      setActionError(null);
    },
    onError: (failure) => {
      setNotice(null);
      setActionError(describeApiError(failure));
    },
  });

  const deleteMutation = useMutation({
    mutationFn: (password: string) => deleteAccount(password),
    onSuccess: async () => {
      setDeletionPassword('');
      await signOut();
      queryClient.clear();
      navigate('/', { replace: true });
    },
    onError: (failure) => {
      setNotice(null);
      setActionError(describeApiError(failure));
    },
  });

  function reportNotice(message: string) {
    setNotice(message);
    setActionError(null);
  }

  function reportError(message: string) {
    setActionError(message);
    setNotice(null);
  }

  function handleDelete(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (deletionPassword.length < MIN_PASSWORD_LENGTH) {
      setActionError('Enter your current password to confirm deletion.');
      return;
    }
    setActionError(null);
    deleteMutation.mutate(deletionPassword);
  }

  const preferences = preferencesQuery.data ?? null;

  return (
    <div className="space-y-8">
      <header className="space-y-3">
        <p className="text-sm font-semibold uppercase tracking-[0.2em] text-cyan-400">
          Phase 7 · Profile
        </p>
        <h1 className="text-3xl font-bold tracking-tight text-slate-50">
          Your preferences and data
        </h1>
        <p className="max-w-2xl text-sm leading-relaxed text-slate-400">
          Everything here is explicit. Recommendations use these stored signals
          only; there is no click, view, or behavioral tracking, and nothing is
          shared with other accounts.
        </p>
      </header>

      <section className="rounded-2xl border border-slate-800 bg-slate-900/40 p-5">
        <h2 className="text-base font-semibold text-slate-100">Account</h2>
        <dl className="mt-3 grid gap-3 sm:grid-cols-3">
          <div>
            <dt className="text-xs uppercase tracking-wide text-slate-500">
              Username
            </dt>
            <dd className="text-sm text-slate-200">{user?.username}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-slate-500">
              Role
            </dt>
            <dd className="text-sm text-slate-200">{user?.role}</dd>
          </div>
          <div>
            <dt className="text-xs uppercase tracking-wide text-slate-500">
              Session
            </dt>
            <dd className="text-sm text-slate-200">
              Server-side cookie (not stored in browser storage)
            </dd>
          </div>
        </dl>
        <div className="mt-4 flex flex-wrap gap-3">
          <Link
            to="/for-you"
            className="rounded-lg bg-cyan-500 px-4 py-2 text-sm font-semibold text-slate-950 transition-colors hover:bg-cyan-400"
          >
            Open personalized recommendations
          </Link>
          <button
            type="button"
            onClick={() => void signOut()}
            className={secondaryButtonClass}
          >
            Sign out
          </button>
        </div>
      </section>

      {notice ? (
        <p
          role="status"
          className="rounded-xl border border-cyan-400/30 bg-cyan-500/10 p-3 text-sm text-cyan-200"
        >
          {notice}
        </p>
      ) : null}
      {actionError ? (
        <p
          role="alert"
          className="rounded-xl border border-red-500/30 bg-red-500/10 p-3 text-sm text-red-200"
        >
          {actionError}
        </p>
      ) : null}

      {preferencesQuery.isPending ? (
        <p role="status" className="text-sm text-slate-400">
          Loading preferences…
        </p>
      ) : null}
      {preferencesQuery.isError ? (
        <p role="alert" className="text-sm text-red-300">
          {describeApiError(preferencesQuery.error)}
        </p>
      ) : null}
      {preferences ? (
        <PreferencesEditor
          key={preferences.updatedAt ?? 'empty'}
          preferences={preferences}
          categories={categoriesQuery.data}
          onNotice={reportNotice}
          onError={reportError}
        />
      ) : null}

      <section className="space-y-4">
        <div>
          <h2 className="text-base font-semibold text-slate-100">
            Explicit item feedback
          </h2>
          <p className="mt-1 text-xs text-slate-500">
            Likes and saves are positive signals. Dislikes are negative evidence
            and are excluded from personalized results. Removing feedback deletes
            that item&apos;s row entirely.
          </p>
        </div>

        {feedbackQuery.isError ? (
          <p role="alert" className="text-sm text-red-300">
            {describeApiError(feedbackQuery.error)}
          </p>
        ) : null}

        <div className="grid gap-4 lg:grid-cols-3">
          <FeedbackGroup
            title="Saved items"
            description="Explicitly saved for later."
            entries={savedEntries}
            removing={removeMutation.isPending}
            onRemove={(itemId) => removeMutation.mutate(itemId)}
          />
          <FeedbackGroup
            title="Liked items"
            description="Positive evidence for recommendations."
            entries={likedEntries}
            removing={removeMutation.isPending}
            onRemove={(itemId) => removeMutation.mutate(itemId)}
          />
          <FeedbackGroup
            title="Disliked items"
            description="Negative evidence; excluded from personalized results."
            entries={dislikedEntries}
            removing={removeMutation.isPending}
            onRemove={(itemId) => removeMutation.mutate(itemId)}
          />
        </div>

        {feedbackQuery.isSuccess && (feedbackQuery.data ?? []).length === 0 ? (
          <p className="text-sm text-slate-400">
            Add feedback from the{' '}
            <Link to="/catalog" className="text-cyan-300 underline">
              catalog
            </Link>
            .
          </p>
        ) : null}
      </section>

      <section className="space-y-4 rounded-2xl border border-red-500/20 bg-red-500/5 p-5">
        <div>
          <h2 className="text-base font-semibold text-red-100">
            Privacy and account deletion
          </h2>
          <ul className="mt-2 list-disc space-y-1 pl-5 text-sm text-red-100/80">
            <li>You can inspect your data on this page at any time.</li>
            <li>No analytics, click history, or behavioral profiles exist.</li>
            <li>
              Deleting your account immediately removes your preferences and
              feedback. Catalog items and shared embeddings are not affected.
            </li>
          </ul>
        </div>

        {!deletionVisible ? (
          <button
            type="button"
            onClick={() => {
              setDeletionVisible(true);
              setActionError(null);
            }}
            className="rounded-lg border border-red-400/50 px-3 py-2 text-sm font-medium text-red-200 transition-colors hover:border-red-300"
          >
            Delete my account…
          </button>
        ) : (
          <form onSubmit={handleDelete} className="space-y-3">
            <p className="text-sm text-red-100/90">
              This cannot be undone. Enter your current password to confirm.
            </p>
            <label
              htmlFor="deletion-password"
              className="block text-sm font-medium text-red-100"
            >
              Current password
            </label>
            <input
              id="deletion-password"
              type="password"
              autoComplete="current-password"
              value={deletionPassword}
              onChange={(event) => setDeletionPassword(event.target.value)}
              className={inputClass}
            />
            <div className="flex flex-wrap gap-3">
              <button
                type="submit"
                disabled={deleteMutation.isPending}
                className="rounded-lg bg-red-500 px-4 py-2 text-sm font-semibold text-slate-950 transition-colors hover:bg-red-400 disabled:cursor-not-allowed disabled:opacity-60"
              >
                {deleteMutation.isPending
                  ? 'Deleting…'
                  : 'Permanently delete my account'}
              </button>
              <button
                type="button"
                onClick={() => {
                  setDeletionVisible(false);
                  setDeletionPassword('');
                }}
                className={secondaryButtonClass}
              >
                Cancel
              </button>
            </div>
          </form>
        )}
      </section>
    </div>
  );
}
